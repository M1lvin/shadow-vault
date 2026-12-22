package kg.ecla.shadowvault.controller;

import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import kg.ecla.shadowvault.model.SecurityReport;
import kg.ecla.shadowvault.model.SecurityReport.Finding;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.VaultService;

final class SecurityCenterController implements AutoCloseable {
    @FXML private Label checked, attention, weak, reused, groupCount, auditStatus;
    @FXML private Button refreshAudit, openFinding;
    @FXML private TableView<Finding> findings;
    @FXML private TableColumn<Finding, String> findingTitle, findingCategory, findingReasons;
    private final Tasks tasks;
    private final Session session;
    private final VaultService service;
    private final Consumer<Finding> open;

    SecurityCenterController(Tasks tasks, Session session, VaultService service, Consumer<Finding> open) {
        this.tasks = tasks;
        this.session = session;
        this.service = service;
        this.open = open;
    }

    @FXML private void initialize() {
        checked.setGraphic(Glyph.SHIELD.icon());
        attention.setGraphic(Glyph.ALERT.icon());
        weak.setGraphic(Glyph.KEY.icon());
        reused.setGraphic(Glyph.COPY.icon());
        findings.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        findingTitle.setCellValueFactory(row -> new ReadOnlyStringWrapper(row.getValue().title()));
        findingCategory.setCellValueFactory(row -> new ReadOnlyStringWrapper(row.getValue().category().name()));
        findingReasons.setCellValueFactory(row -> new ReadOnlyStringWrapper(String.join(" ", row.getValue().reasons())));
        findingReasons.setCellFactory(column -> new TableCell<>() {
            private final Label label = new Label();
            {
                label.setWrapText(true);
                label.maxWidthProperty().bind(column.widthProperty().subtract(24));
                label.setMinHeight(USE_PREF_SIZE);
            }
            @Override protected void updateItem(String reason, boolean empty) {
                super.updateItem(reason, empty);
                label.setText(empty ? "" : reason);
                setGraphic(empty ? null : label);
            }
        });
        openFinding.disableProperty().bind(findings.getSelectionModel().selectedItemProperty().isNull());
        findings.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) open();
        });
    }

    @FXML void refresh() {
        if (refreshAudit.isDisabled()) return;
        refreshAudit.setDisable(true);
        findings.getItems().clear();
        for (Label count : new Label[]{checked, attention, weak, reused}) count.setText("—");
        groupCount.setText("");
        auditStatus.getStyleClass().remove("error");
        auditStatus.setText("Checking passwords…");
        tasks.run(() -> service.audit(session), this::display, error -> {
            refreshAudit.setDisable(false);
            auditStatus.getStyleClass().add("error");
            auditStatus.setText("Password check failed. Check the vault file and try Refresh.");
        }, true);
    }

    private void display(SecurityReport report) {
        refreshAudit.setDisable(false);
        checked.setText(Integer.toString(report.checked()));
        attention.setText(Integer.toString(report.attention()));
        weak.setText(Integer.toString(report.weak()));
        reused.setText(Integer.toString(report.reused()));
        groupCount.setText(report.reuseGroups() + (report.reuseGroups() == 1 ? " reuse group" : " reuse groups"));
        if (report.checked() == 0) auditStatus.setText("No passwords to check.");
        else if (report.attention() == 0) auditStatus.setText("No obvious issues found.");
        else auditStatus.setText("Select a finding to review the saved login.");
        findings.getItems().setAll(report.findings());
    }

    @FXML private void open() {
        var selected = findings.getSelectionModel().getSelectedItem();
        if (selected != null) open.accept(selected);
    }

    void openFailed() {
        auditStatus.getStyleClass().add("error");
        auditStatus.setText("Could not open this item. Refresh the report and try again.");
    }

    void focus() { findings.requestFocus(); }

    @Override public void close() {
        tasks.close();
        if (findings != null) findings.getItems().clear();
    }
}
