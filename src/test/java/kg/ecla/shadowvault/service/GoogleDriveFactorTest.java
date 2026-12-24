package kg.ecla.shadowvault.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class GoogleDriveFactorTest {
    @TempDir Path dir;

    private static Map<String, String> params(String raw) {
        Map<String, String> fields = new HashMap<>();
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            fields.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), UTF_8));
        }
        return fields;
    }

    private static int callback(String target) throws IOException {
        var conn = (HttpURLConnection) URI.create(target).toURL().openConnection(Proxy.NO_PROXY);
        conn.setConnectTimeout(3000);
        conn.setReadTimeout(3000);
        try { return conn.getResponseCode(); } finally { conn.disconnect(); }
    }

    private static byte[] body(HttpRequest request) {
        var buffer = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override public void onSubscribe(Flow.Subscription s) { s.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer chunk) { while (chunk.hasRemaining()) buffer.write(chunk.get()); }
            @Override public void onError(Throwable t) { fail("Unexpected HTTP body error"); }
            @Override public void onComplete() {}
        });
        return buffer.toByteArray();
    }

    private Path desktop() throws IOException {
        return Files.writeString(dir.resolve("desktop.json"), """
                {"installed":{"client_id":"demo.apps.googleusercontent.com","token_uri":"https://invalid.test"}}
                """);
    }

    @Test void oauthStatePkceAndLimitedDrivePayloadRoundTrip() throws Exception {
        var challenge = new AtomicReference<String>();
        var states = new HashSet<String>();
        byte[] random = new byte[32];
        new java.security.SecureRandom().nextBytes(random);
        var factor = new GoogleDriveFactor(dir, url -> {
            assertEquals("https", url.getScheme());
            assertEquals("accounts.google.com", url.getHost());
            var params = params(url.getRawQuery());
            assertEquals("https://www.googleapis.com/auth/drive.appdata", params.get("scope"));
            assertEquals("online", params.get("access_type"));
            assertEquals("S256", params.get("code_challenge_method"));
            challenge.set(params.get("code_challenge"));
            var target = params.get("redirect_uri");
            assertEquals("127.0.0.1", URI.create(target).getHost());
            var state = params.get("state");
            assertTrue(states.add(state));
            assertEquals(400, callback(target + "?code=sample&state=wrong"));
            assertEquals(400, callback(target + "?code=sample&state=" + state + "&state=" + state));
            assertEquals(400, callback(target + "?error=denied&code=sample&state=" + state));
            assertEquals(200, callback(target + "?code=sample&state=" + state));
        }, (req, limit) -> {
            assertEquals("https", req.uri().getScheme());
            assertTrue(req.timeout().orElseThrow().compareTo(Duration.ofSeconds(30)) < 0);
            if (req.uri().getHost().equals("oauth2.googleapis.com")) {
                var params = params(new String(body(req), UTF_8));
                assertTrue(challenge.get().equals(GoogleAuthorization.challenge(params.get("code_verifier"))));
                assertTrue(params.containsKey("code"));
                return "{\"token_type\":\"Bearer\",\"access_token\":\"demo\"}".getBytes(UTF_8);
            }
            assertEquals("www.googleapis.com", req.uri().getHost());
            assertTrue(req.headers().firstValue("Authorization").isPresent());
            if (req.method().equals("POST")) {
                var upload = body(req);
                String boundary = req.headers().firstValue("Content-Type").orElseThrow().split("boundary=")[1];
                int end = upload.length - ("\r\n--" + boundary + "--\r\n").length();
                assertTrue(Arrays.equals(random, Arrays.copyOfRange(upload, end - 32, end)));
                assertTrue(new String(upload, 0, end - 32, UTF_8).contains("\"appDataFolder\""));
                return "{\"id\":\"demo-reference\"}".getBytes(UTF_8);
            }
            assertEquals("/drive/v3/files/demo-reference", req.uri().getPath());
            assertEquals(32, limit);
            return random.clone();
        });
        factor.installClient(desktop());
        assertTrue(factor.configured());
        assertEquals("demo-reference", factor.create(random));
        assertTrue(Arrays.equals(random, factor.read("demo-reference")));
        assertEquals(2, states.size());
    }

    @Test void deniedConsentNeverExchangesACode() throws Exception {
        var factor = new GoogleDriveFactor(dir, url -> {
            var p = params(url.getRawQuery());
            assertEquals(200, callback(p.get("redirect_uri") + "?error=access_denied&state=" + p.get("state")));
        }, (_, _) -> { throw new AssertionError("Unexpected request"); });
        factor.installClient(desktop());
        assertThrows(IOException.class, () -> factor.read("valid"));
    }

    @Test void invalidConfigurationOrFileIdCannotOpenBrowser() throws Exception {
        var factor = new GoogleDriveFactor(dir, _ -> fail("Unexpected browser"),
                (_, _) -> { throw new AssertionError("Unexpected request"); });
        assertFalse(factor.configured());
        assertThrows(IOException.class, () -> factor.installClient(Files.writeString(dir.resolve("web.json"), "{\"web\":{}}")));
        assertThrows(IOException.class, () -> factor.read("valid"));
        factor.installClient(desktop());
        assertThrows(IOException.class, () -> factor.read("../invalid?alt=media"));
        assertThrows(IOException.class, () -> factor.create(new byte[64]));
    }
}
