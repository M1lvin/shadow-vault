package kg.ecla.shadowvault.controller;

import java.util.*;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import kg.ecla.shadowvault.model.*;
import kg.ecla.shadowvault.model.AccountMap.*;
import kg.ecla.shadowvault.security.Session;
import kg.ecla.shadowvault.service.VaultService;

final class MapController implements AutoCloseable {
    @FXML private StackPane mapHost;
    @FXML private ScrollPane mapPanel;
    @FXML private HBox mapTools;
    @FXML private VBox mapBlank, mapLinks, linkSheet, linkFields;
    @FXML private Label mapCount, mapTitle, mapCategory, mapSecurity, mapBadge, mapZoom, mapError, mapBlankIcon, mapMode;
    @FXML private Label linkHeading, linkHelp, linkPreview, linkVersion, linkError;
    @FXML private Button mapNewLogin, mapNewLink, mapOpen, mapLoss, mapFit, mapZoomIn, mapZoomOut, linkSave;
    @FXML private TextField mapSearch;
    @FXML private ComboBox<UUID> mapProvider, mapAccount;
    @FXML private ComboBox<Kind> mapKind;
    private final VaultController vault;
    private final VaultService service;
    private final Session session;
    private final Tasks tasks;
    private MapSurface surface;
    private MapDiagram diagram;
    private UUID selected;
    private boolean loss, loading;
    private Link removal;
    private List<UUID> matches = List.of();

    MapController(VaultController vault, VaultService service, Session session, Tasks tasks) {
        this.vault = vault;
        this.service = service;
        this.session = session;
        this.tasks = tasks;
    }

    @FXML private void initialize() {
        surface = new MapSurface(id -> select(id, false), this::open, value -> mapZoom.setText(value + "%"));
        mapHost.getChildren().addFirst(surface);
        appearance(vault.preferences());
        mapBlankIcon.setGraphic(Glyph.MAP.icon());
        mapNewLink.setGraphic(Glyph.LINK.icon());
        mapOpen.setGraphic(Glyph.EXTERNAL.icon());
        mapZoomIn.setGraphic(Glyph.PLUS.icon());
        mapZoomOut.setGraphic(Glyph.MINUS.icon());
        mapFit.setGraphic(Glyph.FIT.icon());
        Tooltip.install(surface, new Tooltip("Drag to move  ·  Scroll to zoom  ·  Double-click to open"));
        mapSearch.textProperty().addListener((_, _, query) -> find(query));
        mapKind.getItems().setAll(Kind.values());
        mapKind.valueProperty().addListener(_ -> preview());
        for (var box : List.of(mapProvider, mapAccount)) {
            box.setConverter(new StringConverter<>() {
                @Override public String toString(UUID id) {
                    return id == null || diagram == null ? "" : diagram.names().getOrDefault(id, "");
                }
                @Override public UUID fromString(String s) { throw new UnsupportedOperationException(); }
            });
            box.valueProperty().addListener(_ -> preview());
        }
        show(mapPanel, false);
        show(mapTools, false);
    }

    void appearance(Preferences p) { surface.appearance(p); }
    void focus() { if (selected == null) mapNewLogin.requestFocus(); else surface.requestFocus(); }
    void search() { mapSearch.requestFocus(); mapSearch.selectAll(); }
    void error(String text) { mapError.setText(text); show(mapError, true); }

    private static void show(Node n, boolean value) {
        n.setManaged(value);
        n.setVisible(value);
    }

    private record Snapshot(MapDiagram diagram, Listing sidebar) {}

    void refresh(UUID preferred) {
        if (loading) return;
        busy(true);
        mapSearch.clear();
        show(mapError, false);
        tasks.run(() -> new Snapshot(MapDiagram.arrange(service.accountMap(session)),
                new Listing(List.of(), service.categories(session), false)), result -> {
            diagram = result.diagram();
            vault.mapLoaded(result.sidebar());
            selected = null;
            loss = false;
            surface.display(diagram);
            int n = diagram.order().size(), l = diagram.routes().size();
            show(mapBlank, n == 0);
            show(mapPanel, n > 0);
            show(mapTools, n > 0);
            mapCount.setText(count(n, "account") + "  ·  " + count(l, "link"));
            busy(false);
            select(preferred != null && diagram.points().containsKey(preferred)
                    ? preferred : n == 0 ? null : diagram.order().getFirst(), false);
            focus();
        }, _ -> {
            busy(false);
            mapHost.setDisable(true);
            mapPanel.setDisable(true);
            mapNewLink.setDisable(true);
            mapSearch.setDisable(true);
            mapCount.setText("Map unavailable");
            error("Could not load this map. Select Shadow Map in the sidebar to retry.");
        }, true);
    }

    private void busy(boolean value) {
        loading = value;
        mapNewLogin.setDisable(value);
        mapNewLink.setDisable(value || diagram == null || diagram.order().size() < 2);
        mapSearch.setDisable(value || diagram == null || diagram.order().isEmpty());
        mapPanel.setDisable(value);
        mapHost.setDisable(value);
        mapTools.setDisable(value);
    }

    private static String count(int n, String label) { return n + " " + label + (n == 1 ? "" : "s"); }

    private void find(String query) {
        if (diagram == null) return;
        String q = query.strip().toLowerCase(Locale.ROOT);
        matches = q.isEmpty() ? List.of() : diagram.order().stream()
                .filter(id -> diagram.names().get(id).toLowerCase(Locale.ROOT).contains(q)).toList();
        if (!matches.isEmpty()) select(matches.getFirst(), true);
        mode();
    }

    private void mode() {
        boolean missing = !mapSearch.getText().isBlank() && matches.isEmpty();
        show(mapMode, loss || missing);
        mapMode.setText(missing ? "No matches" : "Loss simulation");
    }

    @FXML private void findNext() {
        if (!matches.isEmpty()) select(matches.get((matches.indexOf(selected) + 1) % matches.size()), true);
    }

    boolean escape() {
        if (loss) simulate();
        else if (!mapSearch.getText().isEmpty()) { mapSearch.clear(); focus(); }
        else return false;
        return true;
    }

    @FXML void newLogin() { if (!loading) vault.newMapLogin(); }
    @FXML private void open() { if (selected != null && !loading) vault.openMapItem(selected); }
    @FXML private void zoomIn() { surface.zoom(1.2); }
    @FXML private void zoomOut() { surface.zoom(1 / 1.2); }
    @FXML private void fit() { surface.fit(); focus(); }
    @FXML private void simulate() {
        loss = !loss;
        if (loss) { mapSearch.clear(); surface.fit(); }
        render(false);
    }

    private void select(UUID id, boolean center) {
        selected = id;
        loss = false;
        render(center);
    }

    private void render(boolean center) {
        mode();
        if (selected == null) {
            surface.mark(null, false, Map.of(), false);
            return;
        }
        var data = diagram.data();
        var item = data.account(selected);
        var finding = data.finding(selected);
        ItemCells.itemBadge(mapBadge, item.title(), false);
        mapTitle.setText(diagram.names().get(selected));
        mapCategory.setText(item.category().name());
        mapSecurity.setText(finding == null ? "No password flags" : finding.weak() && finding.reused()
                ? "Weak and reused password" : finding.weak() ? "Weak password" : finding.reused() ? "Reused password" : "Missing password");
        mapSecurity.setGraphic((finding == null ? Glyph.CHECK : Glyph.ALERT).icon());
        mapSecurity.getStyleClass().setAll("label", "type-13", finding == null ? "map-safe" : "map-warning");
        mapLoss.setGraphic((loss ? Glyph.UNDO : Glyph.MAP).icon());
        mapLoss.setText(loss ? "End simulation" : "Simulate loss");
        mapPanel.setVvalue(0);
        mapLinks.getChildren().clear();
        var steps = new HashMap<UUID, Integer>();
        if (loss) {
            var paths = data.impact(selected);
            heading(count(paths.size(), "account") + " at risk");
            hint(paths.isEmpty() ? "No downstream links recorded." :
                    "These accounts may be affected. Other ways to sign in could still work.");
            for (var path : paths) {
                steps.put(path.id(), path.steps());
                String via = path.steps() == 1 ? "Direct" : "Via " + diagram.names().get(path.via().provider());
                row(path.id(), path.via().kind() + "  ·  " + via, null);
            }
        } else {
            var in = data.incoming(selected);
            var out = data.outgoing(selected);
            if (in.isEmpty() && out.isEmpty()) {
                heading("No links yet");
                hint(data.accounts().size() < 2 ? "Save another login to create your first link."
                        : "Add a link if you use this account to sign in to another service or recover access.");
            }
            if (!in.isEmpty()) heading("Access via");
            for (var link : in) row(link.provider(), link.kind().toString(), link);
            if (!out.isEmpty()) heading("Provides access to");
            for (var link : out) row(link.account(), link.kind().toString(), link);
        }
        surface.mark(selected, loss, steps, center);
        Appearance.enter(mapLinks, vault.preferences().motion(), 0, 7);
    }

    private void heading(String text) {
        var label = new Label(text);
        label.getStyleClass().add("map-section");
        mapLinks.getChildren().add(label);
    }

    private void hint(String text) {
        var label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().addAll("muted", "type-13");
        mapLinks.getChildren().add(label);
    }

    private void row(UUID id, String detail, Link link) {
        String name = diagram.names().get(id);
        var title = new Label(name);
        var caption = new Label(detail);
        caption.getStyleClass().addAll("small", "muted");
        var lines = new VBox(2, title, caption);
        lines.setMinWidth(0);
        var icon = new Label();
        ItemCells.itemBadge(icon, diagram.data().account(id).title(), false);
        var graphic = new HBox(9, icon, lines);
        graphic.setAlignment(Pos.CENTER_LEFT);
        var go = new Button("", graphic);
        go.getStyleClass().add("map-neighbor");
        go.setAccessibleText(name + ", " + detail);
        go.setTooltip(new Tooltip(name + "  ·  " + detail));
        go.setMinWidth(0);
        go.setMaxWidth(Double.MAX_VALUE);
        go.setOnAction(_ -> { select(id, true); focus(); });
        HBox.setHgrow(go, Priority.ALWAYS);
        var line = new HBox(3, go);
        line.setAlignment(Pos.CENTER_LEFT);
        if (link != null) {
            var remove = new Button("", Glyph.CROSS.icon());
            remove.setAccessibleText("Remove " + detail + " link for " + name);
            remove.setTooltip(new Tooltip("Remove link"));
            remove.getStyleClass().add("map-unlink");
            remove.setOnAction(_ -> editLink(link));
            line.getChildren().add(remove);
        }
        mapLinks.getChildren().add(line);
    }

    @FXML private void link() { editLink(null); }

    private void editLink(Link link) {
        removal = link;
        boolean adding = link == null;
        linkHeading.setText(adding ? "New link" : "Remove link?");
        linkHelp.setText(adding ? "Which account gives you access to another?" : "Both logins will stay in your vault.");
        linkSave.setText(adding ? "Save link" : "Remove link");
        show(linkFields, adding);
        show(linkError, false);
        show(linkVersion, adding && diagram.routes().isEmpty());
        mapProvider.getItems().setAll(diagram.order());
        mapAccount.getItems().setAll(diagram.order());
        mapProvider.setValue(adding ? selected : link.provider());
        mapKind.setValue(adding ? Kind.SIGN_IN : link.kind());
        mapAccount.setValue(adding ? null : link.account());
        mapAccount.setPromptText("Choose a login");
        preview();
        vault.modal(linkSheet);
        if (adding) mapAccount.requestFocus();
        else linkSave.requestFocus();
    }

    private Link chosen() {
        UUID a = mapProvider.getValue(), b = mapAccount.getValue();
        if (a == null || b == null || a.equals(b) || mapKind.getValue() == null) return null;
        return new Link(a, b, mapKind.getValue());
    }

    private void preview() {
        Link link = chosen();
        boolean duplicate = link != null && removal == null && diagram.data().outgoing(link.provider()).contains(link);
        linkSave.setDisable(link == null || duplicate);
        String text = "Choose two different logins.";
        if (link != null) {
            String action = link.kind() == Kind.SIGN_IN ? " to sign in to " : " to recover ";
            text = "Use " + diagram.names().get(link.provider()) + action + diagram.names().get(link.account()) + ".";
        }
        linkPreview.setText(duplicate ? "This link already exists." : text);
    }

    @FXML private void cancelLink() { vault.dismiss(); }

    @FXML private void saveLink() {
        Link link = chosen();
        if (link == null || loading) return;
        boolean adding = removal == null;
        linkSheet.setDisable(true);
        tasks.run(() -> {
            if (adding) service.addLink(session, link);
            else service.removeLink(session, link);
            return link;
        }, saved -> {
            linkSheet.setDisable(false);
            vault.clearModal();
            refresh(adding ? saved.provider() : selected);
        }, _ -> {
            linkSheet.setDisable(false);
            linkError.setText("Could not save this change. Check the vault and try again.");
            show(linkError, true);
        });
    }

    @Override public void close() {
        tasks.close();
        if (surface != null) surface.close();
        diagram = null;
    }
}
