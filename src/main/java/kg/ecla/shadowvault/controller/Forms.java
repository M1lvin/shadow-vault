package kg.ecla.shadowvault.controller;

import java.util.Map;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.service.ValidationException;

final class Forms {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private record Position(VBox parent, int index) {}

    private Forms() {}

    // Keep Enter for a new line and let Tab leave multi-line fields.
    static void multilineKeys(TextArea text, Control previous, Button cancel, Button save) {
        text.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.TAB && !e.isControlDown()) {
                (e.isShiftDown() ? previous : cancel).requestFocus();
                e.consume();
            } else if (e.getCode() == KeyCode.ENTER && e.isControlDown()) {
                save.fire();
                e.consume();
            }
        });
    }

    static void clearOnEdit(Map<String, Control> fields, Label message) {
        for (var control : fields.values()) {
            if (control instanceof TextInputControl input) {
                input.textProperty().addListener((_, _, _) -> {
                    if (input.getPseudoClassStates().contains(INVALID)) reset(fields, message);
                });
            }
        }
    }

    static void reset(Map<String, Control> fields, Label message) {
        fields.values().forEach(field -> field.pseudoClassStateChanged(INVALID, false));
        if (message.getUserData() instanceof Position original) {
            ((VBox) message.getParent()).getChildren().remove(message);
            original.parent().getChildren().add(original.index(), message);
            message.setUserData(null);
        }
        message.setText("");
    }

    static void error(Map<String, Control> fields, Label message, Exception error) {
        if (error instanceof ValidationException validation) {
            Control field = fields.get(validation.field());
            field.pseudoClassStateChanged(INVALID, true);
            field.requestFocus();
            // A row may wrap a field with an icon or group several fields in a grid.
            Node row = field;
            while (row.getParent() != null && !(row.getParent() instanceof VBox)) row = row.getParent();
            if (!(row.getParent() instanceof VBox column)) {
                message.setText(validation.getMessage());
                return;
            }
            VBox original = (VBox) message.getParent();
            message.setUserData(new Position(original, original.getChildren().indexOf(message)));
            original.getChildren().remove(message);
            column.getChildren().add(column.getChildren().indexOf(row) + 1, message);
            message.setText(validation.getMessage());
        } else {
            message.setText("Vault operation failed. Check the file and try again.");
        }
    }
}
