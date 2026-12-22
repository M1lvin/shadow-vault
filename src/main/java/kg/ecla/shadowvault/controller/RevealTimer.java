package kg.ecla.shadowvault.controller;

import javafx.animation.Animation;
import javafx.animation.PauseTransition;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import javafx.util.Duration;

/** The countdown uses the masking transition itself, with no second clock or password reference. */
final class RevealTimer {
    private final PauseTransition timer = new PauseTransition();
    private final Button button;
    private final ChangeListener<Boolean> onMinimize;
    private Stage stage;
    private int remaining;

    RevealTimer(Button button, Runnable refresh) {
        this.button = button;
        onMinimize = (_, _, hidden) -> {
            if (hidden) {
                stop();
                refresh.run();
            }
        };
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
            // Minimize always masks a revealed value, even when the session stays unlocked.
            if (button.getScene() != null && button.getScene().getWindow() instanceof Stage window) {
                if (window.isIconified()) return;
                stage = window;
                stage.iconifiedProperty().addListener(onMinimize);
            }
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
        if (stage != null) {
            stage.iconifiedProperty().removeListener(onMinimize);
            stage = null;
        }
        timer.stop();
        button.setText("Show");
    }
}
