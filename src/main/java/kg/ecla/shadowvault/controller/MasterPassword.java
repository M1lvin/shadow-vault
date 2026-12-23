package kg.ecla.shadowvault.controller;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

/** Change only the rendering. Copy, cut and accessibility still use the password control. */
final class MasterPassword implements AutoCloseable {
    private final PasswordField field;
    private final Button button;
    private final ReadOnlyBooleanProperty windowFocused;
    private final RevealTimer timer;
    private boolean visible;
    private final ChangeListener<Boolean> focus = (_, _, active) -> {
        if (!active) mask();
    };

    MasterPassword(PasswordField field, Button button, ReadOnlyBooleanProperty windowFocused) {
        this.field = field;
        this.button = button;
        this.windowFocused = windowFocused;
        timer = new RevealTimer(button, this::refresh);
        field.setSkin(new TextFieldSkin(field) {
            @Override protected String maskText(String text) {
                return visible ? text : super.maskText(text);
            }
        });
        button.setAccessibleText("Show master password");
        windowFocused.addListener(focus);
        field.getParent().addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (visible && e.getCode() == KeyCode.ESCAPE) {
                mask();
                e.consume();
            }
        });
    }

    void toggle(int seconds) {
        timer.toggle(seconds);
        refresh();
        field.requestFocus();
    }

    void mask() {
        timer.stop();
        refresh();
    }

    private void refresh() {
        if (visible == timer.shown()) return;
        visible = timer.shown();
        button.setAccessibleText(visible ? "Hide master password" : "Show master password");
        // TextFieldSkin recomputes maskText on text invalidation. Preserve the editing range.
        int caret = field.getCaretPosition(), anchor = field.getAnchor();
        field.setText(field.getText());
        field.selectRange(anchor, caret);
    }

    @Override public void close() {
        windowFocused.removeListener(focus);
        field.setText("");
        mask();
    }
}
