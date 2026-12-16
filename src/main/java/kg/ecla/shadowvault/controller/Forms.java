package kg.ecla.shadowvault.controller;

import java.util.Map;
import javafx.css.PseudoClass;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import kg.ecla.shadowvault.service.ValidationException;

final class Forms {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private record Position(VBox parent, int index) {}

    private Forms() {}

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
            // Keep the error next to the input. The title and category share a grid.
            VBox original = (VBox) message.getParent();
            var row = field.getParent() instanceof GridPane grid ? grid : field;
            VBox column = (VBox) row.getParent();
            message.setUserData(new Position(original, original.getChildren().indexOf(message)));
            original.getChildren().remove(message);
            column.getChildren().add(column.getChildren().indexOf(row) + 1, message);
            message.setText(validation.getMessage());
        } else {
            message.setText("Vault operation failed. Check the file and try again.");
        }
    }
}
