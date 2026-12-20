package kg.ecla.shadowvault.controller;

import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.scene.control.Button;
import javafx.util.Duration;

/** The countdown uses the masking transition itself, with no second clock or password reference. */
final class RevealTimer {
    private final PauseTransition timer = new PauseTransition();
    private final Button button;
    private int remaining;

    RevealTimer(Button button, Runnable refresh) {
        this.button = button;
        button.setGraphic(Glyph.EYE.icon());
        stop();
        timer.currentTimeProperty().addListener((_, _, elapsed) -> {
            int seconds = (int) Math.ceil(timer.getDuration().subtract(elapsed).toSeconds());
            if (seconds > 0 && seconds != remaining && shown()) update(seconds);
        });
        timer.setOnFinished(_ -> {
            stop();
            refresh.run();
        });
    }

    boolean shown() { return timer.getStatus() == Animation.Status.RUNNING; }

    void toggle(int seconds) {
        if (shown()) {
            stop();
        } else {
            timer.setDuration(Duration.seconds(seconds));
            update(seconds);
            timer.playFromStart();
        }
    }

    private void update(int seconds) {
        remaining = seconds;
        button.setText("Hide " + seconds + "s");
    }

    void stop() {
        timer.stop();
        button.setText("Show");
    }
}
