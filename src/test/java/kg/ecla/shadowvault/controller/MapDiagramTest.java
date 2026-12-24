package kg.ecla.shadowvault.controller;

import java.util.*;
import javafx.geometry.Point2D;
import kg.ecla.shadowvault.model.AccountMap;
import kg.ecla.shadowvault.model.AccountMap.Account;
import kg.ecla.shadowvault.model.AccountMap.Link;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.SecurityReport;
import org.junit.jupiter.api.Test;

import static kg.ecla.shadowvault.model.AccountMap.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class MapDiagramTest {
    private static MapDiagram layout(List<UUID> ids, List<Link> links) {
        var accounts = ids.stream().map(id -> new Account(id, "Cloud", Category.NONE)).toList();
        return MapDiagram.arrange(new AccountMap(accounts, links,
                new SecurityReport(ids.size(), 0, 0, 0, List.of())));
    }

    @Test void focusKeepsDirectionAndKindsWithoutDuplicatingMutualAccounts() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
        var overview = layout(List.of(a, b, c, d), List.of(
                new Link(a, b, SIGN_IN), new Link(a, b, RECOVERY), new Link(b, a, RECOVERY),
                new Link(b, c, SIGN_IN), new Link(c, d, RECOVERY)));
        var view = overview.focus(b);
        assertEquals(Point2D.ZERO, view.points().get(b));
        assertTrue(view.points().get(a).getX() < 0);
        assertTrue(view.points().get(c).getX() > 0);
        assertEquals(Set.of(a, b, c), view.points().keySet());
        assertEquals(3, view.order().size());
        assertEquals(4, view.routes().size());
        assertEquals(4, view.routes().stream().map(r -> r.at(.5)).distinct().count());
        assertEquals(4, new HashSet<>(view.names().values()).size());
        assertEquals(overview.names(), view.names());
        assertEquals(5, overview.routes().size());
        assertEquals(List.of(b, c, d), overview.data().impact(a).stream().map(AccountMap.Impact::id).toList());
    }

    @Test void largeFanAndIsolatedAccountFitTheirBounds() {
        var ids = new ArrayList<UUID>();
        var links = new ArrayList<Link>();
        UUID origin = UUID.randomUUID(), isolated = UUID.randomUUID();
        ids.add(origin);
        ids.add(isolated);
        for (int i = 0; i < 100; i++) {
            var id = UUID.randomUUID();
            ids.add(id);
            links.add(i % 2 == 0 ? new Link(origin, id, SIGN_IN) : new Link(id, origin, RECOVERY));
        }
        var map = layout(ids, links);
        var view = map.focus(origin);
        assertEquals(101, view.points().size());
        assertEquals(100, view.routes().size());
        for (var p : view.points().values()) {
            assertTrue(Math.abs(p.getX()) + 75 <= view.width() / 2);
            assertTrue(Math.abs(p.getY()) + 75 <= view.height() / 2);
            for (var q : view.points().values()) if (p != q) assertTrue(p.distance(q) > 120);
        }
        var one = map.focus(isolated);
        assertEquals(Map.of(isolated, Point2D.ZERO), one.points());
        assertTrue(one.routes().isEmpty());
    }
}
