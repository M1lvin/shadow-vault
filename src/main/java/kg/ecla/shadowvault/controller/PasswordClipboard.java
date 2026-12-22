package kg.ecla.shadowvault.controller;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.IntConsumer;
import javafx.animation.PauseTransition;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.util.Duration;

// The controller and scheduler both run on the FX thread in production.
final class PasswordClipboard implements AutoCloseable {
    interface Port {
        boolean put(String text, String token);
        boolean owns(String text, String token);
        void clear();
    }

    interface Scheduler {
        Runnable after(int seconds, Runnable work);
    }

    private final Port port;
    private final Scheduler scheduler;
    private Lease lease;
    private IntConsumer countdown = _ -> {};

    void onCountdown(IntConsumer listener) { countdown = listener; }
    private int seconds = 20;

    PasswordClipboard(Port port, Scheduler scheduler) {
        this.port = port;
        this.scheduler = scheduler;
    }

    static PasswordClipboard system() {
        return timed(new SystemPort());
    }

    static PasswordClipboard timed(Port port) {
        return new PasswordClipboard(port, (seconds, work) -> {
            var pause = new PauseTransition(Duration.seconds(seconds));
            pause.setOnFinished(e -> work.run());
            pause.play();
            return pause::stop;
        });
    }

    void setTimeout(int seconds) { this.seconds = seconds; }

    String copy(String text) {
        var next = new Lease(text);
        try {
            if (!port.put(text, next.token)) return "Could not copy to the clipboard.";
        } catch (RuntimeException ex) {
            return "Could not copy to the clipboard.";
        }
        if (lease != null) lease.release();
        lease = next;
        next.cancel = scheduler.after(seconds, () -> expire(next));
        countdown.accept(seconds);
        return "Copied. Clears in " + seconds + " seconds if unchanged.";
    }

    private void expire(Lease expected) {
        if (lease != expected) return;
        lease = null;
        try {
            if (port.owns(expected.text, expected.token)) port.clear();
        } catch (RuntimeException ignored) {
            // Clipboard access can fail when another application has it open.
        } finally {
            expected.release();
            countdown.accept(0);
        }
    }

    @Override public void close() {
        if (lease != null) expire(lease);
    }

    private static final class Lease {
        private final String token = UUID.randomUUID().toString();
        private String text;
        private Runnable cancel = () -> {};

        Lease(String text) { this.text = text; }
        void release() {
            cancel.run();
            cancel = () -> {};
            text = null;
        }
    }

    private static final class SystemPort implements Port {
        private static final DataFormat OWNER = new DataFormat("application/x-shadow-vault-copy");

        private static ByteBuffer marker(String token) {
            return ByteBuffer.wrap(token.getBytes(StandardCharsets.US_ASCII));
        }

        @Override public boolean put(String text, String token) {
            var content = new ClipboardContent();
            content.putString(text);
            content.put(OWNER, marker(token));
            return Clipboard.getSystemClipboard().setContent(content);
        }

        @Override public boolean owns(String text, String token) {
            var clipboard = Clipboard.getSystemClipboard();
            var types = clipboard.getContentTypes();
            return types.containsAll(java.util.Set.of(OWNER, DataFormat.PLAIN_TEXT))
                    && types.stream().allMatch(type -> type == OWNER || type == DataFormat.PLAIN_TEXT)
                    && text.equals(clipboard.getString()) && marker(token).equals(clipboard.getContent(OWNER));
        }

        @Override public void clear() { Clipboard.getSystemClipboard().clear(); }
    }
}
