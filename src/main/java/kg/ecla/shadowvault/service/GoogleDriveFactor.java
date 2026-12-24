package kg.ecla.shadowvault.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import kg.ecla.shadowvault.model.UnlockMethod;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Authorization to read the exact private Drive file, plus successful authenticated unwrap,
 * proves access. No email, identity claims or browser-provided file IDs are trusted. */
public final class GoogleDriveFactor implements UnlockFactor {
    private static final String TOKEN = "https://oauth2.googleapis.com/token";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id";
    private static final String FILES = "https://www.googleapis.com/drive/v3/files/";
    private final Path config;
    private final GoogleAuthorization.Browser browser;
    private final Transport transport;

    @FunctionalInterface interface Transport {
        byte[] send(HttpRequest request, int limit) throws IOException, InterruptedException;
    }

    public GoogleDriveFactor(Path profile) {
        this(profile, url -> java.awt.Desktop.getDesktop().browse(url), GoogleDriveFactor::https);
    }

    GoogleDriveFactor(Path profile, GoogleAuthorization.Browser browser, Transport transport) {
        this.config = profile.resolve(".shadow-vault-google.json");
        this.browser = browser;
        this.transport = transport;
    }

    @Override public UnlockMethod method() { return UnlockMethod.GOOGLE; }

    private static byte[] https(HttpRequest request, int limit) throws IOException, InterruptedException {
        try (var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10)).build()) {
            var response = client.send(request, BodyHandlers.limiting(BodyHandlers.ofByteArray(), limit));
            if (response.statusCode() != 200) {
                Arrays.fill(response.body(), (byte) 0);
                throw new IOException("Google request failed.");
            }
            return response.body();
        }
    }

    private static HttpRequest.Builder request(String uri) {
        return HttpRequest.newBuilder(URI.create(uri)).timeout(Duration.ofSeconds(25));
    }

    private static JsonObject json(byte[] bytes) throws IOException {
        try {
            return JsonParser.parseString(new String(bytes, UTF_8)).getAsJsonObject();
        } catch (RuntimeException badJson) {
            throw new IOException("Invalid Google data.");
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static String field(JsonObject obj, String name) throws IOException {
        var element = obj.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString())
            throw new IOException("Missing Google data.");
        return element.getAsString();
    }

    private static JsonObject desktop(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing desktop client.");
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(16385);
            if (data.length > 16384) throw new IOException("Invalid desktop client.");
            var obj = json(data).get("installed");
            if (obj == null || !obj.isJsonObject()) throw new IOException("Expected a desktop client.");
            var client = obj.getAsJsonObject();
            String id = field(client, "client_id");
            if (!id.matches("[a-zA-Z0-9_-]{1,200}\\.apps\\.googleusercontent\\.com"))
                throw new IOException("Invalid client ID.");
            var result = new JsonObject();
            result.addProperty("client_id", id);
            result.addProperty("client_secret", client.has("client_secret") ? field(client, "client_secret") : "");
            return result;
        }
    }

    public boolean configured() {
        try { desktop(config); return true; }
        catch (IOException ignored) { return false; }
    }

    // Only copy the client fields. Endpoint addresses always come from this class.
    public void installClient(Path path) throws IOException {
        var obj = new JsonObject();
        obj.add("installed", desktop(path));
        Path tmp = Files.createTempFile(config.getParent(), ".shadow-vault-oauth-", ".tmp");
        try {
            Files.writeString(tmp, obj.toString());
            Files.move(tmp, config, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private String authorize() throws IOException, InterruptedException {
        var settings = desktop(config);
        byte[] form = GoogleAuthorization.authorize(field(settings, "client_id"), field(settings, "client_secret"), browser);
        try {
            var tokenRequest = request(TOKEN).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(form)).build();
            var response = json(transport.send(tokenRequest, 16384));
            if (!"Bearer".equalsIgnoreCase(field(response, "token_type"))) throw new IOException("Invalid token type.");
            return "Bearer " + field(response, "access_token");
        } finally {
            Arrays.fill(form, (byte) 0);
        }
    }

    private static void validId(String id) throws IOException {
        if (!id.matches("[A-Za-z0-9_-]{1,256}")) throw new IOException("Invalid Drive file ID.");
    }

    @Override public String create(byte[] material) throws IOException, InterruptedException {
        if (material.length != 32) throw new IOException("Invalid factor size.");
        String token = authorize();
        String boundary = "sv" + UUID.randomUUID();
        byte[] prefix = ("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                + "{\"name\":\"unlock-" + UUID.randomUUID() + "\",\"parents\":[\"appDataFolder\"]}"
                + "\r\n--" + boundary + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(UTF_8);
        byte[] end = ("\r\n--" + boundary + "--\r\n").getBytes(UTF_8);
        byte[] body = ByteBuffer.allocate(prefix.length + material.length + end.length)
                .put(prefix).put(material).put(end).array();
        try {
            var upload = request(UPLOAD).header("Authorization", token)
                    .header("Content-Type", "multipart/related; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            String id = field(json(transport.send(upload, 4096)), "id");
            validId(id);
            return id;
        } finally {
            Arrays.fill(body, (byte) 0);
        }
    }

    @Override public byte[] read(String reference) throws IOException, InterruptedException {
        validId(reference);
        var download = request(FILES + reference + "?alt=media").header("Authorization", authorize()).GET().build();
        byte[] bytes = transport.send(download, 32);
        if (bytes.length == 32) return bytes;
        Arrays.fill(bytes, (byte) 0);
        throw new IOException("Invalid Google factor.");
    }
}
