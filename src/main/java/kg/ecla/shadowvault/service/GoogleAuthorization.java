package kg.ecla.shadowvault.service;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Desktop OAuth authorization code flow. The only callback is an ephemeral loopback address. */
final class GoogleAuthorization {
    @FunctionalInterface interface Browser { void open(URI url) throws IOException; }

    private static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();
    private static final SecureRandom RANDOM = new SecureRandom();

    private static String nonce() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return URL.encodeToString(bytes);
    }

    static String challenge(String verifier) {
        try {
            return URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static String encode(String value) { return URLEncoder.encode(value, UTF_8); }

    static byte[] authorize(String client, String secret, Browser browser) throws IOException, InterruptedException {
        String verifier = nonce();
        String state = nonce();
        var result = new ArrayBlockingQueue<String>(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 2);
        String host = "127.0.0.1:" + server.getAddress().getPort();
        String redirect = "http://" + host + "/";
        try {
            server.createContext("/", exchange -> callback(exchange, host, state, result));
            server.start();
            browser.open(URI.create("https://accounts.google.com/o/oauth2/v2/auth?response_type=code"
                    + "&client_id=" + encode(client) + "&redirect_uri=" + encode(redirect)
                    + "&state=" + state + "&code_challenge_method=S256&code_challenge=" + challenge(verifier)
                    + "&scope=" + encode(SCOPE) + "&access_type=online&prompt=select_account"));
            String code = result.poll(120, TimeUnit.SECONDS);
            if (code == null || code.isBlank()) throw new IOException("Google authorization cancelled.");
            return ("grant_type=authorization_code&client_id=" + encode(client)
                    + (secret.isEmpty() ? "" : "&client_secret=" + encode(secret))
                    + "&redirect_uri=" + encode(redirect) + "&code=" + encode(code)
                    + "&code_verifier=" + verifier).getBytes(UTF_8);
        } finally {
            server.stop(0);
        }
    }

    private static void callback(HttpExchange exchange, String host, String state,
                                 ArrayBlockingQueue<String> result) throws IOException {
        try (exchange) {
            URI uri = exchange.getRequestURI();
            String query = uri.getRawQuery();
            if (!"GET".equals(exchange.getRequestMethod()) || !"/".equals(uri.getRawPath()) || uri.isAbsolute()
                    || !host.equals(exchange.getRequestHeaders().getFirst("Host")) || query == null
                    || query.length() > 8192 || !result.isEmpty()) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            Map<String,String> fields = new HashMap<>();
            for (String pair : query.split("&")) {
                int split = pair.indexOf('=');
                if (split <= 0 || fields.putIfAbsent(URLDecoder.decode(pair.substring(0, split), UTF_8),
                        URLDecoder.decode(pair.substring(split + 1), UTF_8)) != null) {
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
            }
            if (!state.equals(fields.get("state")) || fields.containsKey("code") == fields.containsKey("error")) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            headers.set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
            headers.set("Referrer-Policy", "no-referrer");
            headers.set("Content-Type", "text/plain; charset=utf-8");
            byte[] page = "Return to Shadow Vault to finish. You can close this tab.".getBytes(UTF_8);
            exchange.sendResponseHeaders(200, page.length);
            try (var out = exchange.getResponseBody()) { out.write(page); }
            result.offer(fields.getOrDefault("code", ""));
        }
    }
}
