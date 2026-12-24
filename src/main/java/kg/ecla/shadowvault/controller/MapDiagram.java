package kg.ecla.shadowvault.controller;

import java.util.*;
import javafx.geometry.Point2D;
import kg.ecla.shadowvault.model.AccountMap;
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
        var routes = new ArrayList<Route>();
        var all = new HashSet<>(data.links());
        for (var link : data.links()) {
            var a = points.get(link.provider());
            var b = points.get(link.account());
            var delta = b.subtract(a);
            var perpendicular = new Point2D(-delta.getY(), delta.getX()).normalize();
            double bend = Math.min(70, delta.magnitude() * .16);
            var other = link.kind() == AccountMap.Kind.SIGN_IN ? AccountMap.Kind.RECOVERY : AccountMap.Kind.SIGN_IN;
            if (all.contains(new Link(link.provider(), link.account(), other)))
                bend *= link.kind() == AccountMap.Kind.SIGN_IN ? .55 : 2;
            var control = a.midpoint(b).add(perpendicular.multiply(bend));
            routes.add(new Route(link, a.add(control.subtract(a).normalize().multiply(32)),
                    control, b.add(control.subtract(b).normalize().multiply(34))));
        }
        return new MapDiagram(data, order, Map.copyOf(points), List.copyOf(routes),
                Map.copyOf(names), 2 * x + 158, 2 * y + 158);
    }
}
