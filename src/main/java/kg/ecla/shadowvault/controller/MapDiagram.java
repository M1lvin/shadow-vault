package kg.ecla.shadowvault.controller;

import java.util.*;
import javafx.geometry.Point2D;
import kg.ecla.shadowvault.model.AccountMap;
import kg.ecla.shadowvault.model.Category;
import kg.ecla.shadowvault.model.SecurityReport;
import kg.ecla.shadowvault.model.AccountMap.Link;
import kg.ecla.shadowvault.model.AccountMap.Account;

/** Geometry is computed once on the vault worker. Stable ordering keeps duplicate titles distinct. */
record MapDiagram(AccountMap data, List<UUID> order, Map<UUID, Point2D> points, List<Route> routes,
                  Map<UUID, String> names, double width, double height) {
    record Route(Link link, Point2D from, Point2D control, Point2D to) {
        Point2D at(double t) {
            double u = 1 - t;
            return from.multiply(u * u).add(control.multiply(2 * u * t)).add(to.multiply(t * t));
        }
    }

    static MapDiagram arrange(AccountMap data) {
        var ranked = new ArrayList<>(data.accounts());
        ranked.sort(Comparator.<Account>comparingInt(item ->
                data.outgoing(item.id()).size() * 2 + data.incoming(item.id()).size()).reversed());
        var rank = new HashMap<UUID, Integer>();
        for (int i = 0; i < ranked.size(); i++) rank.put(ranked.get(i).id(), i);
        var adjacent = new HashMap<UUID, Set<UUID>>();
        var counts = new HashMap<String, Integer>();
        for (var item : data.accounts()) {
            adjacent.put(item.id(), new TreeSet<>(Comparator.comparingInt(rank::get)));
            counts.merge(item.title(), 1, Integer::sum);
        }
        var names = new HashMap<UUID, String>();
        var numbers = new HashMap<String, Integer>();
        for (var item : data.accounts()) {
            String title = item.title();
            names.put(item.id(), counts.get(title) == 1 ? title
                    : title + "  ·  " + numbers.merge(title, 1, Integer::sum));
        }
        for (var link : data.links()) {
            adjacent.get(link.provider()).add(link.account());
            adjacent.get(link.account()).add(link.provider());
        }
        // Visit adjacent accounts together. Cycles and deep chains never use the call stack.
        var visited = new LinkedHashSet<UUID>();
        var stack = new ArrayDeque<UUID>();
        for (Account root : ranked) {
            stack.push(root.id());
            while (!stack.isEmpty()) {
                var id = stack.pop();
                if (visited.add(id)) adjacent.get(id).forEach(stack::push);
            }
        }
        var order = List.copyOf(visited);
        var points = new HashMap<UUID, Point2D>();
        double x = 0, y = 0;
        if (!order.isEmpty()) points.put(order.getFirst(), Point2D.ZERO);
        for (int first = 1, ring = 1; first < order.size(); ring++) {
            int count = Math.min(8 * ring, order.size() - first);
            double radius = count <= 5 && ring == 1 ? 177 : 204 * ring;
            // Leave the label below the hub clear when a ring has an even number of accounts.
            double offset = count % 2 == 0 ? -Math.PI / 2 + Math.PI / count : -Math.PI / 2;
            for (int k = 0; k < count; k++) {
                double angle = count == 1 ? 0 : offset + (k * 2 * Math.PI / count);
                Point2D point = new Point2D(Math.cos(angle) * radius, Math.sin(angle) * radius * .91);
                points.put(order.get(first + k), point);
                x = Math.max(x, Math.abs(point.getX()));
                y = Math.max(y, Math.abs(point.getY()));
            }
            first += count;
        }
        if (order.size() == 2) {
            x /= 2;
            points.put(order.getFirst(), new Point2D(-x, 0));
            points.put(order.getLast(), new Point2D(x, 0));
        }
        return create(data, order, points, data.links(), Map.copyOf(names), x, y, null);
    }

    /** Fictional metadata only. These IDs are never sent to the vault service. */
    static MapDiagram demo() {
        var items = new ArrayList<Account>();
        var category = new Category(null, "Demo");
        for (String name : List.of("Primary mail", "Studio", "GitHub", "Cloud drive", "Travel", "Music", "Wallet"))
            items.add(new Account(new UUID(0, items.size() + 1), name, category));
        var links = new ArrayList<Link>();
        var mail = items.getFirst().id();
        var studio = items.get(1).id();
        var drive = items.get(3).id();
        links.add(new Link(mail, studio, AccountMap.Kind.SIGN_IN));
        links.add(new Link(studio, items.get(2).id(), AccountMap.Kind.RECOVERY));
        links.add(new Link(mail, drive, AccountMap.Kind.SIGN_IN));
        links.add(new Link(drive, items.get(4).id(), AccountMap.Kind.SIGN_IN));
        links.add(new Link(mail, items.get(5).id(), AccountMap.Kind.RECOVERY));
        links.add(new Link(items.get(6).id(), mail, AccountMap.Kind.RECOVERY));
        var findings = List.of(1, 4).stream().map(items::get)
                .map(a -> new SecurityReport.Finding(
                        a.id(), a.title(), category, true, false, List.of("Simulated warning"))).toList();
        return arrange(new AccountMap(items, links,
                new SecurityReport(items.size(), 2, 0, 0, findings)));
    }

    /** Place providers on the left and dependants on the right. Keep mutual links on one node. */
    MapDiagram focus(UUID id) {
        var left = new LinkedHashSet<UUID>();
        var right = new LinkedHashSet<UUID>();
        var edges = new ArrayList<Link>();
        for (var link : data.incoming(id)) {
            left.add(link.provider());
            edges.add(link);
        }
        for (var link : data.outgoing(id)) {
            if (!left.contains(link.account())) right.add(link.account());
            edges.add(link);
        }
        var positions = new LinkedHashMap<UUID, Point2D>();
        positions.put(id, Point2D.ZERO);
        fan(left, positions, -1);
        fan(right, positions, 1);
        double x = 0, y = 0;
        for (var point : positions.values()) {
            x = Math.max(x, Math.abs(point.getX()));
            y = Math.max(y, Math.abs(point.getY()));
        }
        return create(data, List.copyOf(positions.keySet()), positions, edges, names, x, y, id);
    }

    private void fan(Set<UUID> ids, Map<UUID, Point2D> positions, int side) {
        var sorted = new ArrayList<>(ids);
        sorted.sort(Comparator.comparing(names::get, String.CASE_INSENSITIVE_ORDER));
        for (int first = 0, column = 0; first < sorted.size(); column++) {
            int count = Math.min(4 + 2 * column, sorted.size() - first);
            for (int i = 0; i < count; i++) {
                double slot = i - (count - 1) * .5;
                double offset = Math.abs(slot) * 32;
                positions.put(sorted.get(first + i), new Point2D(side * (208 + 183 * column - offset),
                        slot * (count > 3 ? 130 : 155)));
            }
            first += count;
        }
    }

    private static MapDiagram create(AccountMap data, List<UUID> order, Map<UUID, Point2D> points,
                                     List<Link> links, Map<UUID, String> names, double x, double y, UUID focus) {
        var routes = new ArrayList<Route>();
        var all = new HashSet<>(links);
        for (var link : links) {
            var a = points.get(link.provider());
            var b = points.get(link.account());
            var delta = b.subtract(a);
            var perpendicular = new Point2D(-delta.getY(), delta.getX()).normalize();
            double bend = Math.min(70, delta.magnitude() * .16);
            var other = link.kind() == AccountMap.Kind.SIGN_IN ? AccountMap.Kind.RECOVERY : AccountMap.Kind.SIGN_IN;
            if (all.contains(new Link(link.provider(), link.account(), other)))
                bend *= link.kind() == AccountMap.Kind.SIGN_IN ? .55 : 2;
            var control = a.midpoint(b).add(perpendicular.multiply(bend));
            if (focus != null
                    && !all.contains(new Link(link.provider(), link.account(), other))
                    && !all.contains(new Link(link.account(), link.provider(), link.kind()))
                    && !all.contains(new Link(link.account(), link.provider(), other))) {
                // Fan out horizontally before turning toward the outer account.
                var outer = link.provider().equals(focus) ? b : a;
                control = new Point2D(outer.getX() * (outer.getY() == 0 ? .5 : .65), outer.getY() * .24);
            }
            routes.add(new Route(link, a.add(control.subtract(a).normalize().multiply(32)),
                    control, b.add(control.subtract(b).normalize().multiply(34))));
        }
        return new MapDiagram(data, order, Map.copyOf(points), List.copyOf(routes),
                names, 2 * x + 164, 2 * y + 158);
    }
}
