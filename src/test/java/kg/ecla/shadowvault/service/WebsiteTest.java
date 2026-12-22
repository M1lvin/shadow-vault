package kg.ecla.shadowvault.service;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WebsiteTest {
    @Test void onlyWellFormedWebAddressesWithoutCredentialsCanOpen() {
        for (String url : List.of("https://example.test", "http://localhost:8080/a?q=1#info", "HTTPS://[::1]/")) {
            assertEquals(url, VaultService.websiteUri(url).orElseThrow().toString());
        }
        for (String url : List.of("", " ", "example.test", "//example.test", "https:example.test",
                "file:///C:/temp/test", "javascript:void(0)", "mailto:demo@example.test", "https://",
                "https://example.test:", "https://example.test:65536", "https://user@example.test",
                "http://example.test/\nnext", "https://example.test\\other", "https://bad host/")) {
            assertTrue(VaultService.websiteUri(url).isEmpty());
        }
        assertTrue(VaultService.websiteUri(null).isEmpty());
    }
}
