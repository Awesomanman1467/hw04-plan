import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import processing.core.PApplet;
import processing.data.JSONArray;
import processing.data.JSONObject;

final class RouteMap {
    record Point(double lon, double lat) { }
    record Stop(String id, String name, Point point) { }
    record Route(List<Stop> stops, List<List<Point>> paths, double metres) { }
    private record SavedWalk(String pair, double metres, List<Point> points) { }
    private record MapLabel(String name, Point point) { }

    private final double west, south, east, north;
    private final List<List<Point>> roads;
    private final List<MapLabel> labels = new ArrayList<>();
    private final List<Stop> stops = new ArrayList<>();
    private final List<SavedWalk> walks = new ArrayList<>();

    static RouteMap load() throws IOException {
        return new RouteMap(readJson("/downtown-streets.json"), readJson("/downtown-walks.json"));
    }

    private RouteMap(JSONObject streets, JSONObject routes) {
        JSONArray bounds = streets.getJSONArray("bounds");
        west = bounds.getDouble(0);
        south = bounds.getDouble(1);
        east = bounds.getDouble(2);
        north = bounds.getDouble(3);
        JSONArray lines = streets.getJSONArray("roads");
        roads = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            roads.add(points(lines.getJSONArray(i)));
        }
        JSONArray streetLabels = streets.getJSONArray("labels");
        for (int i = 0; i < streetLabels.size(); i++) {
            JSONArray label = streetLabels.getJSONArray(i);
            labels.add(new MapLabel(label.getString(0), new Point(label.getDouble(1), label.getDouble(2))));
        }
        JSONObject places = routes.getJSONObject("stops");
        for (Object key : places.keys()) {
            String id = key.toString();
            JSONArray stop = places.getJSONArray(id);
            stops.add(new Stop(id, stop.getString(0), point(stop.getJSONArray(1))));
        }
        JSONObject paths = routes.getJSONObject("walks");
        for (Object key : paths.keys()) {
            String pair = key.toString();
            JSONObject leg = paths.getJSONObject(pair);
            walks.add(new SavedWalk(pair, leg.getDouble("metres"), points(leg.getJSONArray("shape"))));
        }
    }

    static List<String> readStopOrder(String text) {
        List<String> ids = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String id = line.strip();
            if (!id.isEmpty() && !id.startsWith("#")) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    private Stop findStop(String id) {
        for (Stop stop : stops) {
            if (stop.id().equals(id)) {
                return stop;
            }
        }
        return null;
    }

    private SavedWalk findWalk(String pair) {
        for (SavedWalk walk : walks) {
            if (walk.pair().equals(pair)) {
                return walk;
            }
        }
        return null;
    }

    Route routeFor(List<String> orderedIds) {
        if (orderedIds.isEmpty()) {
            throw new IllegalArgumentException("Add at least one stop to route.txt.");
        }
        List<Stop> ordered = new ArrayList<>();
        for (String raw : orderedIds) {
            String id = raw.strip().toUpperCase(Locale.ROOT);
            Stop stop = findStop(id);
            if (stop == null) {
                throw new IllegalArgumentException("Use activity IDs A, B, C, or D.");
            }
            if (ordered.contains(stop)) {
                throw new IllegalArgumentException("Use each stop only once.");
            }
            ordered.add(stop);
        }

        List<List<Point>> paths = new ArrayList<>();
        double distance = 0;
        for (int i = 1; i < ordered.size(); i++) {
            String from = ordered.get(i - 1).id();
            String to = ordered.get(i).id();
            SavedWalk walk = findWalk(from + to);
            if (walk == null) {
                // The saved line can be drawn in either direction for this demo.
                walk = findWalk(to + from);
                if (walk == null) {
                    throw new IllegalArgumentException("No saved walk from " + from + " to " + to + ".");
                }
                paths.add(walk.points().reversed());
            } else {
                paths.add(walk.points());
            }
            distance += walk.metres();
        }
        return new Route(List.copyOf(ordered), List.copyOf(paths), distance);
    }

    void draw(PApplet app, Route route, int color, float left, float top, float width, float height) {
        // Use the same scale for the streets, walk, and pins. Longitude is shorter at this latitude.
        double lonScale = Math.cos(Math.toRadians((south + north) / 2));
        double scale = Math.min(width / ((east - west) * lonScale), height / (north - south));
        float x0 = left + (float) (width - (east - west) * lonScale * scale) / 2;
        float y0 = top + (float) (height - (north - south) * scale) / 2;

        app.pushStyle();
        app.clip(left, top, width, height);
        app.noStroke();
        app.fill(0xffedf2f1);
        app.rect(left, top, width, height);
        app.noFill();
        app.stroke(0xffcbd7dc);
        app.strokeWeight(1.15f);
        for (List<Point> road : roads) {
            line(app, road, x0, y0, lonScale * scale, scale);
        }
        app.textAlign(PApplet.CENTER, PApplet.CENTER);
        app.textSize(11);
        app.fill(0xff556c7c);
        for (MapLabel label : labels) {
            app.text(label.name(), x(label.point(), x0, lonScale * scale), y(label.point(), y0, scale));
        }
        app.noFill();
        app.strokeCap(PApplet.ROUND);
        app.strokeJoin(PApplet.ROUND);
        app.stroke(0xffffffff);
        app.strokeWeight(9);
        for (List<Point> path : route.paths()) {
            line(app, path, x0, y0, lonScale * scale, scale);
        }
        app.stroke(color);
        app.strokeWeight(5);
        for (List<Point> path : route.paths()) {
            line(app, path, x0, y0, lonScale * scale, scale);
        }
        for (int i = 0; i < route.stops().size(); i++) {
            Point point = route.stops().get(i).point();
            float cx = x(point, x0, lonScale * scale);
            float cy = y(point, y0, scale);
            app.stroke(0xffffffff);
            app.strokeWeight(2.5f);
            app.fill(color);
            app.ellipse(cx, cy, 25, 25);
            app.noStroke();
            app.fill(0xffffffff);
            app.textSize(13);
            app.text(Integer.toString(i + 1), cx, cy - 1);
        }
        app.noClip();
        app.popStyle();
    }

    private void line(PApplet app, List<Point> points, float x0, float y0, double sx, double sy) {
        app.beginShape();
        for (Point p : points) {
            app.vertex(x(p, x0, sx), y(p, y0, sy));
        }
        app.endShape();
    }

    private float x(Point p, float origin, double scale) {
        return origin + (float) ((p.lon() - west) * scale);
    }

    private float y(Point p, float origin, double scale) {
        return origin + (float) ((north - p.lat()) * scale);
    }

    static JSONObject readJson(String path) throws IOException {
        try (InputStream in = RouteMap.class.getResourceAsStream(path)) {
            if (in == null) throw new IOException("Missing map data: " + path);
            return JSONObject.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static Point point(JSONArray point) {
        return new Point(point.getDouble(0), point.getDouble(1));
    }

    static List<Point> points(JSONArray array) {
        List<Point> points = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) points.add(point(array.getJSONArray(i)));
        return List.copyOf(points);
    }
}
