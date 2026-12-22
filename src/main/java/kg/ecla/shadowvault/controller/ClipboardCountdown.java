package kg.ecla.shadowvault.controller;

import java.util.function.BooleanSupplier;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

/** Visual feedback only. PasswordClipboard owns the lease and decides whether to clear it. */
final class ClipboardCountdown {
    private final Label label;
    private final BooleanSupplier motion;
    private final Arc ring = new Arc(0, 0, 12, 12, 90, -360);
    private final Timeline ticks = new Timeline(new KeyFrame(Duration.millis(100), _ -> update()));
    private long start;
    private int seconds, last;

    ClipboardCountdown(Label label, BooleanSupplier motion) {
        this.label = label;
        this.motion = motion;
        var track = new Circle(12);
        track.getStyleClass().add("clipboard-track");
        ring.setType(ArcType.OPEN);
        ring.setManaged(false);
        ring.setCenterX(13);
        ring.setCenterY(13);
        ring.getStyleClass().add("clipboard-ring");
        var symbol = new StackPane(track, ring, Glyph.COPY.icon());
        symbol.setMinSize(26, 26);
        symbol.setMaxSize(26, 26);
        label.setGraphic(symbol);
        ticks.setCycleCount(Animation.INDEFINITE);
    }

    void start(int duration) {
        ticks.stop();
        seconds = duration;
        label.setManaged(seconds > 0);
        label.setVisible(seconds > 0);
        if (seconds == 0) {
            label.setText("");
            return;
        }
        start = System.nanoTime();
        last = 0;
        update();
        ticks.playFromStart();
    }

    private void update() {
        double remaining = Math.max(0, seconds - (System.nanoTime() - start) / 1_000_000_000.0);
        int whole = (int) Math.ceil(remaining);
        if (last != whole) {
            last = whole;
            label.setText("Copied  ·  Clears in " + whole + "s if unchanged");
        }
        ring.setLength(-360 * (motion.getAsBoolean() ? remaining : whole) / seconds);
    }
}
