package kg.ecla.shadowvault.controller;

import java.time.Clock;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.util.Duration;
import kg.ecla.shadowvault.model.Preferences;

/** One timer per unlocked session. A pending lock survives a native file picker or restore. */
final class SessionLock implements AutoCloseable {
    private final Clock clock;
    private Node root;
    private final ReadOnlyBooleanProperty minimized;
    private final BooleanSupplier lock;
    private final EventHandler<InputEvent> activity = this::input;
    private final ChangeListener<Boolean> visibility = (_, _, iconified) -> minimize(iconified);
    private final Timeline timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> check()));
    private long lastInput;
    private Preferences prefs;
    private boolean pending, closed;
    private IntConsumer countdown = seconds -> {};
    private int shownSeconds;

    SessionLock(Clock clock, Node root, ReadOnlyBooleanProperty minimized, Preferences prefs, BooleanSupplier lock) {
        this.clock = clock;
        this.minimized = minimized;
        this.lock = lock;
        this.prefs = prefs;
        lastInput = clock.millis();
        watch(root);
        minimized.addListener(visibility);
        timer.setCycleCount(Timeline.INDEFINITE);
        timer.play();
    }

    // Track the active window, including the modal setup scene.
    void watch(Node target) {
        if (closed) return;
        if (root != null) root.removeEventFilter(InputEvent.ANY, activity);
        root = target;
        root.addEventFilter(InputEvent.ANY, activity);
    }

    void apply(Preferences prefs) { this.prefs = prefs; }

    void onCountdown(IntConsumer countdown) { this.countdown = countdown; }

    private void showSeconds(int value) {
        if (shownSeconds != value) countdown.accept(value);
        shownSeconds = value;
    }

    private void input(InputEvent event) {
        var type = event.getEventType();
        if (type != KeyEvent.KEY_PRESSED && type != MouseEvent.MOUSE_PRESSED
                && type != MouseEvent.MOUSE_MOVED && type != MouseEvent.MOUSE_DRAGGED
                && type != ScrollEvent.SCROLL) return;
        if (check()) event.consume();
        else {
            lastInput = clock.millis();
            showSeconds(0);
        }
    }

    private void minimize(boolean iconified) {
        if (iconified && prefs.lockMinimized()) request();
    }

    private boolean check() {
        long idle = clock.millis() - lastInput;
        if (pending || idle < 0 || idle >= prefs.lockMinutes() * 60_000L
                || (minimized.get() && prefs.lockMinimized())) {
            request();
            return true;
        }
        long remaining = prefs.lockMinutes() * 60_000L - idle;
        showSeconds(remaining > 30_000 ? 0 : (int) ((remaining + 999) / 1000));
        return false;
    }

    void request() {
        if (!closed) pending = !lock.getAsBoolean();
    }

    @Override public void close() {
        closed = true;
        timer.stop();
        minimized.removeListener(visibility);
        root.removeEventFilter(InputEvent.ANY, activity);
    }
}
