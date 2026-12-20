package kg.ecla.shadowvault.controller;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordClipboardTest {
    private final FakeClipboard port = new FakeClipboard();
    private final ArrayList<Timer> timers = new ArrayList<>();
    private final PasswordClipboard clipboard = new PasswordClipboard(port, (seconds, work) -> {
        assertEquals(20, seconds);
        var timer = new Timer(work);
        timers.add(timer);
        return () -> timer.cancelled = true;
    });

    @Test void selectedDurationIsUsedByTheNextCopy() {
        var delay = new java.util.concurrent.atomic.AtomicInteger();
        var configurable = new PasswordClipboard(port, (seconds, work) -> {
            delay.set(seconds);
            return () -> {};
        });
        configurable.setTimeout(15);
        assertTrue(configurable.copy("demo").contains("15 seconds"));
        assertEquals(15, delay.get());
        configurable.close();
        assertNull(port.text);
    }

    @Test void unchangedCopyExpiresAndExternalClipboardSurvives() {
        assertTrue(clipboard.copy("fixture").startsWith("Copied."));
        timers.getFirst().fire.run();
        assertNull(port.text);
        clipboard.copy("fixture");
        port.text = "outside text";
        port.token = null;
        timers.getLast().fire.run();
        assertEquals("outside text", port.text);

        clipboard.copy("fixture");
        port.token = null; // Another application copies exactly the same text.
        timers.getLast().fire.run();
        assertEquals("fixture", port.text);

        clipboard.copy("fixture");
        port.extraFormat = true;
        clipboard.close();
        assertEquals("fixture", port.text);
    }

    @Test void oldTimerCannotClearNewCopyAndClosingCancelsTheLease() {
        clipboard.copy("one");
        clipboard.copy("two");
        assertTrue(timers.getFirst().cancelled);
        timers.getFirst().fire.run();
        assertEquals("two", port.text);
        clipboard.close();
        assertNull(port.text);
        assertTrue(timers.getLast().cancelled);
        port.text = "outside";
        timers.getLast().fire.run();
        assertEquals("outside", port.text);
    }

    @Test void failingClipboardDoesNotReportSuccessOrScheduleCleanup() {
        port.reject = true;
        assertEquals("Could not copy to the clipboard.", clipboard.copy("fixture"));
        assertTrue(timers.isEmpty());
        port.throwOnPut = true;
        assertEquals("Could not copy to the clipboard.", clipboard.copy("fixture"));
        assertTrue(timers.isEmpty());
    }

    private static final class Timer {
        private final Runnable fire;
        private boolean cancelled;
        Timer(Runnable fire) { this.fire = fire; }
    }

    private static final class FakeClipboard implements PasswordClipboard.Port {
        private String text, token;
        private boolean reject, throwOnPut, extraFormat;

        @Override public boolean put(String text, String token) {
            if (throwOnPut) throw new IllegalStateException("Unavailable");
            if (reject) return false;
            this.text = text;
            this.token = token;
            extraFormat = false;
            return true;
        }

        @Override public boolean owns(String text, String token) {
            return !extraFormat && text.equals(this.text) && token.equals(this.token);
        }

        @Override public void clear() { text = token = null; }
    }
}
