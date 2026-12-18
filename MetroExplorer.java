import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import processing.core.PApplet;
import processing.core.PFont;
import processing.core.PGraphics;
import processing.data.JSONArray;
import processing.data.JSONObject;

final class MetroExplorer {
    static final int WIDTH = 940, HEIGHT = 660;
    private static final int MAP_X = 24, MAP_Y = 104, MAP_WIDTH = 625, MAP_HEIGHT = 503;
    private static final float WALK_ANIMATION_MS = 7500f;
    private static final List<Integer> TIME_LIMITS = List.of(4, 8, 9, 12, 16);
    private static final int TIME_BUTTON_WIDTH = 30;
    private static final int MAX_CUSTOM_STOPS = 5;
    private static final int PAGE = 0xff101b25, WATER = 0xff284a5b, LAND = 0xff192c39;
    private static final int LINE = 0xff354a57, PAPER = 0xfff4ead8, MUTED = 0xffa4b6bd;
    private static final int ACCENT = 0xffffbd77, DARK = 0xff18252e;

    private record Stop(String name, RouteMap.Point point, double fraction) { }
    private record Tour(String title, double metres, List<Stop> stops, List<RouteMap.Point> path,
                        double[] cumulative) { }
    private enum PlanMode { ALL, GREEDY, SCIP }

    private final PApplet app;
    private final PFont headline, body, mono;
    private final List<List<RouteMap.Point>> roads, arterials;
    private final List<List<List<RouteMap.Point>>> water;
    private final List<Tour> tours = new ArrayList<>();
    private final WalkingClient walkingClient = new WalkingClient();
    private final List<Stop> customStops = new ArrayList<>();
    private final double centerLon, centerLat, lonScale, mapScale;

    private PGraphics baseMap;
    private float baseZoom, baseX, baseY;
    private float zoom = 1f, panX, panY;
    private boolean dragging, playing = true;
    private boolean dragMoved, building;
    private float dragX, dragY, pressX, pressY, progress;
    private int selected, lastTick = -1;
    private int walkingLimit = 8;
    private int rainPercent;
    private PlanMode mode = PlanMode.ALL;
    private WeatherClient.Forecast forecast;
    private MetroPlanner.Recommendation recommendation;
    private Tour recommendedTour;
    private String planMessage = "";
    private Tour customTour;
    private CompletableFuture<RouteMap.Route> pendingWalk;
    private int lastRequest = -1000;
    private String customMessage = "";

    static MetroExplorer load(PApplet app) throws IOException {
        return new MetroExplorer(app, RouteMap.readJson("/twin-cities.json"));
    }

    private MetroExplorer(PApplet app, JSONObject data) {
        this.app = app;
        headline = app.createFont("Georgia", 48, true);
        body = app.createFont("Segoe UI", 16, true);
        mono = app.createFont("Consolas", 17, true);
        JSONArray bounds = data.getJSONArray("bounds");
        double west = bounds.getDouble(0), south = bounds.getDouble(1);
        double east = bounds.getDouble(2), north = bounds.getDouble(3);
        centerLon = (west + east) / 2;
        centerLat = (south + north) / 2;
        lonScale = Math.cos(Math.toRadians(centerLat));
        mapScale = Math.min((MAP_WIDTH - 22) / ((east - west) * lonScale),
                (MAP_HEIGHT - 24) / (north - south));
        roads = lines(data.getJSONArray("roads"));
        arterials = lines(data.getJSONArray("arterials"));
        water = new ArrayList<>();
        JSONArray polygons = data.getJSONArray("water");
        for (int i = 0; i < polygons.size(); i++) {
            water.add(lines(polygons.getJSONArray(i)));
        }
        JSONArray routes = data.getJSONArray("tours");
        for (int i = 0; i < routes.size(); i++) {
            JSONObject route = routes.getJSONObject(i);
            List<RouteMap.Point> path = RouteMap.points(route.getJSONArray("path"));
            List<Stop> stops = new ArrayList<>();
            JSONArray entries = route.getJSONArray("stops");
            for (int j = 0; j < entries.size(); j++) {
                JSONArray stop = entries.getJSONArray(j);
                stops.add(new Stop(stop.getString(0), new RouteMap.Point(stop.getDouble(1), stop.getDouble(2)),
                        stop.getDouble(3)));
            }
            tours.add(new Tour(route.getString("title"), route.getDouble("metres"), stops, path, distances(path)));
        }
        if (tours.size() != 4) {
            throw new IllegalArgumentException("Expected four saved Twin Cities walks");
        }
    }

    private double[] distances(List<RouteMap.Point> path) {
        double[] cumulative = new double[path.size()];
        for (int i = 1; i < path.size(); i++) {
            cumulative[i] = cumulative[i - 1] + distance(path.get(i - 1), path.get(i));
        }
        return cumulative;
    }

    private double distance(RouteMap.Point a, RouteMap.Point b) {
        return Math.hypot((b.lon() - a.lon()) * lonScale, b.lat() - a.lat());
    }

    private static List<List<RouteMap.Point>> lines(JSONArray shapes) {
        List<List<RouteMap.Point>> result = new ArrayList<>();
        for (int i = 0; i < shapes.size(); i++) {
            result.add(RouteMap.points(shapes.getJSONArray(i)));
        }
        return result;
    }

    void resumeClock(int now) {
        lastTick = now;
    }

    void draw(PGraphics g, int now, float mouseX, float mouseY) {
        finishCustomRoute(now);
        if (currentTour() != null && playing && lastTick >= 0) {
            progress = Math.min(1f, progress + (now - lastTick) / WALK_ANIMATION_MS);
            playing = progress < 1f;
        }
        lastTick = now;
        render(g, progress, mouseX, mouseY);
    }

    // The live view and the GIF render the same frame at different pixel sizes.
    void render(PGraphics g, float fraction, float mouseX, float mouseY) {
        float scale = viewScale(g.width, g.height);
        prepareBaseMap(Math.round(WIDTH * scale), Math.round(HEIGHT * scale));
        g.pushStyle();
        g.pushMatrix();
        g.resetMatrix();
        g.background(PAGE);
        g.translate((g.width - WIDTH * scale) / 2, (g.height - HEIGHT * scale) / 2);
        g.scale(scale);
        g.imageMode(PApplet.CORNER);
        g.image(baseMap, 0, 0, WIDTH, HEIGHT);
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
        label(g, headline, "Twin Cities", 26, 55, 47, PAPER);
        label(g, body, "Lake Minnetonka  /  Minneapolis–Saint Paul  /  Stillwater", 30, 82, 15, MUTED);
        button(g, "HW4 planner   M", 764, 40, 151, 32, false, mouseX, mouseY);

        Tour tour = currentTour();
        g.clip(MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT);
        if (building) {
            g.noStroke();
            g.fill(0xffaac8d0);
            for (Tour saved : tours) {
                for (Stop stop : saved.stops()) {
                    g.circle(x(stop.point()), y(stop.point()), 5);
                }
            }
        }
        if (tour != null) {
            drawRoute(g, tour, fraction);
        } else if (building) {
            for (int i = 0; i < customStops.size(); i++) {
                drawPin(g, customStops.get(i), i + 1, true);
            }
        }
        g.noClip();
        drawMapTools(g, mouseX, mouseY);
        drawSidebar(g, tour, fraction, mouseX, mouseY);
        label(g, body, "Roads: MetroGIS  ·  Water: USGS  ·  Walking paths: FOSSGIS / © OpenStreetMap contributors",
                26, 633, 11, MUTED);
        g.popMatrix();
        g.popStyle();
    }

    private Tour currentTour() {
        return mode == PlanMode.ALL ? sourceTour() : recommendedTour;
    }

    static float viewScale(int width, int height) {
        return Math.min(width / (float) WIDTH, height / (float) HEIGHT);
    }

    private Tour sourceTour() {
        return building ? customTour : tours.get(selected);
    }

    private void updatePlan(int now) {
        recommendation = null;
        recommendedTour = null;
        planMessage = "";
        restart(now);
        if (mode == PlanMode.ALL) return;
        Tour source = sourceTour();
        if (source == null) {
            planMessage = "Route your stops first.";
            return;
        }
        try {
            if (forecast == null) forecast = new WeatherClient().readSaved();
            WeatherClient.Hour example = null;
            for (WeatherClient.Hour hour : forecast.hours()) {
                if (hour.precipitationPercent() != null && hour.precipitationPercent() == rainPercent) {
                    example = hour;
                    break;
                }
            }
            if (example == null) {
                planMessage = "Saved rain example unavailable.";
                return;
            }
            List<Activity> candidates = new ArrayList<>();
            List<Integer> walkTimes = new ArrayList<>();
            for (int i = 1; i < source.stops().size(); i++) {
                Stop stop = source.stops().get(i);
                candidates.add(MetroPlanner.activityFor(i, stop.name()));
                walkTimes.add(MetroPlanner.walkMinutes(source.metres() * stop.fraction()));
            }
            recommendation = MetroPlanner.pick(candidates, walkTimes, walkingLimit * 60, forecast,
                    example, mode == PlanMode.SCIP);
            if (recommendation == null) {
                planMessage = "No visit fits this time limit.";
                return;
            }
            recommendedTour = trimToPlan(source);
        } catch (UnsupportedOperationException pendingMilestone) {
            planMessage = mode == PlanMode.SCIP ? "Finish Milestones 2 and 4." : "Finish Milestones 2 and 3.";
        } catch (IOException unavailable) {
            planMessage = "Saved weather unavailable.";
            System.err.println(unavailable.getMessage());
        }
    }

    private Tour trimToPlan(Tour source) {
        Stop destination = source.stops().get(recommendation.lastStop());
        double fraction = destination.fraction();
        double expected = source.cumulative()[source.path().size() - 1] * fraction;
        int closest = 0;
        double closestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < source.path().size(); i++) {
            double gap = distance(destination.point(), source.path().get(i));
            if (gap < closestDistance || (gap == closestDistance
                    && Math.abs(source.cumulative()[i] - expected) < Math.abs(source.cumulative()[closest] - expected))) {
                closest = i;
                closestDistance = gap;
            }
        }
        List<RouteMap.Point> path = source.path().subList(0, closest + 1);
        List<Stop> stops = new ArrayList<>();
        stops.add(source.stops().getFirst());
        for (int i : recommendation.stopIndices()) {
            Stop stop = source.stops().get(i);
            double progress = fraction == 0 ? 0 : stop.fraction() / fraction;
            stops.add(new Stop(stop.name(), stop.point(), progress));
        }
        return new Tour(source.title(), source.metres() * fraction, stops, path, distances(path));
    }

    private void prepareBaseMap(int width, int height) {
        boolean resized = baseMap == null || baseMap.width != width || baseMap.height != height;
        if (!resized && zoom == baseZoom && panX == baseX && panY == baseY) return;
        if (resized) baseMap = app.createGraphics(width, height, PApplet.JAVA2D);
        baseMap.beginDraw();
        baseMap.background(PAGE);
        baseMap.scale(width / (float) WIDTH, height / (float) HEIGHT);
        fillRect(baseMap, MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT, LAND);
        baseMap.clip(MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT);
        baseMap.stroke(0xff233946);
        baseMap.strokeWeight(0.6f);
        for (int x = MAP_X + 29; x < MAP_X + MAP_WIDTH; x += 42) {
            baseMap.line(x, MAP_Y, x, MAP_Y + MAP_HEIGHT);
        }
        for (int y = MAP_Y + 22; y < MAP_Y + MAP_HEIGHT; y += 42) {
            baseMap.line(MAP_X, y, MAP_X + MAP_WIDTH, y);
        }
        baseMap.noStroke();
        baseMap.fill(WATER);
        for (List<List<RouteMap.Point>> polygon : water) {
            for (List<RouteMap.Point> ring : polygon) {
                baseMap.beginShape();
                vertices(baseMap, ring);
                baseMap.endShape(PApplet.CLOSE);
            }
        }
        baseMap.noFill();
        baseMap.strokeCap(PApplet.ROUND);
        baseMap.strokeJoin(PApplet.ROUND);
        baseMap.stroke(0xff3b525f);
        baseMap.strokeWeight(0.8f);
        for (List<RouteMap.Point> road : roads) drawLine(baseMap, road);
        baseMap.stroke(0xff58717d);
        baseMap.strokeWeight(1.25f);
        for (List<RouteMap.Point> road : arterials) drawLine(baseMap, road);
        city(baseMap, "Minneapolis", -93.291, 45.019, 15);
        city(baseMap, "Saint Paul", -93.091, 44.988, 15);
        city(baseMap, "Stillwater", -92.834, 45.090, 15);
        city(baseMap, "Lake Minnetonka", -93.648, 44.931, 13);
        city(baseMap, "Wayzata", -93.536, 45.007, 11);
        city(baseMap, "Excelsior", -93.588, 44.874, 11);
        city(baseMap, "White Bear Lake", -92.994, 45.108, 11);
        city(baseMap, "Bloomington", -93.306, 44.821, 11);
        baseMap.noClip();
        baseMap.endDraw();
        baseZoom = zoom;
        baseX = panX;
        baseY = panY;
    }

    private void city(PGraphics g, String name, double lon, double lat, int size) {
        g.textAlign(PApplet.CENTER, PApplet.BASELINE);
        RouteMap.Point location = new RouteMap.Point(lon, lat);
        label(g, size >= 15 ? headline : body, name, x(location), y(location), size, MUTED);
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
    }

    private void drawRoute(PGraphics g, Tour tour, float fraction) {
        g.noFill();
        g.strokeJoin(PApplet.ROUND);
        g.strokeCap(PApplet.ROUND);
        g.stroke(0xff18242c);
        g.strokeWeight(8f);
        drawLine(g, tour.path());
        g.stroke(0xff98724e);
        g.strokeWeight(2.2f);
        drawLine(g, tour.path());
        g.stroke(ACCENT);
        g.strokeWeight(4f);
        RouteMap.Point head = drawProgress(g, tour, fraction);
        for (int i = 0; i < tour.stops().size(); i++) {
            Stop stop = tour.stops().get(i);
            drawPin(g, stop, i + 1, stop.fraction() <= fraction);
        }
        if (fraction > 0.025f && fraction < 0.975f) {
            g.noStroke();
            g.fill(0x66ffbd77);
            g.circle(x(head), y(head), 20);
            g.fill(PAPER);
            g.circle(x(head), y(head), 8);
        }
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
    }

    private void drawPin(PGraphics g, Stop stop, int number, boolean reached) {
        g.stroke(reached ? ACCENT : 0xffc49767);
        g.strokeWeight(1.3f);
        g.fill(reached ? ACCENT : DARK);
        g.circle(x(stop.point()), y(stop.point()), 19);
        g.textAlign(PApplet.CENTER, PApplet.CENTER);
        label(g, mono, Integer.toString(number), x(stop.point()), y(stop.point()) - 0.2f, 11,
                reached ? PAGE : PAPER);
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
    }

    private RouteMap.Point drawProgress(PGraphics g, Tour tour, float fraction) {
        double[] lengths = tour.cumulative();
        double target = lengths[lengths.length - 1] * fraction;
        List<RouteMap.Point> path = tour.path();
        RouteMap.Point head = path.get(0);
        g.beginShape();
        g.vertex(x(head), y(head));
        for (int i = 1; i < path.size(); i++) {
            RouteMap.Point next = path.get(i);
            if (lengths[i] > target) {
                double partial = (target - lengths[i - 1]) / (lengths[i] - lengths[i - 1]);
                head = new RouteMap.Point(head.lon() + (next.lon() - head.lon()) * partial,
                        head.lat() + (next.lat() - head.lat()) * partial);
                g.vertex(x(head), y(head));
                break;
            }
            head = next;
            g.vertex(x(head), y(head));
        }
        g.endShape();
        return head;
    }

    private void drawMapTools(PGraphics g, float mouseX, float mouseY) {
        button(g, "−", 38, 560, 32, 30, false, mouseX, mouseY);
        button(g, "+", 74, 560, 32, 30, false, mouseX, mouseY);
        button(g, "Fit", 110, 560, 43, 30, false, mouseX, mouseY);
        int scaleKm = zoom < 1.8f ? 10 : 5;
        float scaleBar = (float) (mapScale * zoom * scaleKm * 1000 / 111320);
        float right = MAP_X + MAP_WIDTH - 19;
        g.stroke(MUTED);
        g.strokeWeight(1.3f);
        g.line(right - scaleBar, 578, right, 578);
        g.line(right - scaleBar, 574, right - scaleBar, 582);
        g.line(right, 574, right, 582);
        label(g, mono, scaleKm + " km", right - scaleBar, 595, 11, PAPER);
        g.textAlign(PApplet.CENTER, PApplet.BASELINE);
        label(g, mono, "N", 623, 132, 12, PAPER);
        g.stroke(MUTED);
        g.line(623, 137, 623, 149);
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
    }

    private void drawSidebar(PGraphics g, Tour tour, float fraction, float mouseX, float mouseY) {
        button(g, "Saved walks", 675, 104, 116, 29, !building, mouseX, mouseY);
        button(g, "Build a walk", 799, 104, 116, 29, building, mouseX, mouseY);
        if (building) {
            label(g, body, "Click landmarks or place your own stops.", 675, 155, 12, MUTED);
            button(g, "Undo", 675, 167, 51, 27, false, mouseX, mouseY);
            button(g, "Clear", 732, 167, 51, 27, false, mouseX, mouseY);
            String action = pendingWalk == null ? "Route stops" : "Finding a route…";
            button(g, action, 790, 167, 125, 27, pendingWalk == null && customStops.size() >= 2, mouseX, mouseY);
            Stop hovered = nearbyLandmark(mouseX, mouseY);
            label(g, body, customMessage.isEmpty() && hovered != null ? hovered.name() : customMessage,
                    675, 212, 12, MUTED);
        } else {
            for (int i = 0; i < tours.size(); i++) {
                button(g, tours.get(i).title(), tourX(i), tourY(i), 116, 27, i == selected, mouseX, mouseY);
            }
        }

        PlanMode[] methods = PlanMode.values();
        for (int i = 0; i < methods.length; i++) {
            PlanMode method = methods[i];
            String title = switch (method) {
                case ALL -> "All stops";
                case GREEDY -> "Greedy";
                case SCIP -> "SCIP";
            };
            button(g, title, methodX(i), 220, 75, 25, mode == method, mouseX, mouseY);
        }
        if (tour != null) {
            label(g, headline, String.format(Locale.ROOT, "%.1f km", tour.metres() / 1000), 673, 278, 33, PAPER);
            String estimate = mode == PlanMode.ALL
                    ? "Walk " + clock(MetroPlanner.walkMinutes(tour.metres())) + "  ·  " + MetroPlanner.WALK_SPEED_KMH + " km/h"
                    : "Walk " + clock(recommendation.walkMinutes()) + "  +  visits " + clock(recommendation.visitMinutes());
            label(g, body, estimate, 675, 294, 12, MUTED);
        } else {
            String title = sourceTour() == null ? customStops.size() + " stops" : "No plan";
            label(g, headline, title, 673, 278, 31, PAPER);
            label(g, body, planMessage, 675, 294, 12, ACCENT);
        }
        label(g, body, mode == PlanMode.ALL ? "Walk limit" : "Time limit", 675, 319, 12, MUTED);
        for (int i = 0; i < TIME_LIMITS.size(); i++) {
            int hours = TIME_LIMITS.get(i);
            button(g, hours + "h", timeX(i), 302, TIME_BUTTON_WIDTH, 23, hours == walkingLimit, mouseX, mouseY);
        }
        if (mode != PlanMode.ALL) {
            button(g, "Rain " + rainPercent + "%", 834, 329, 81, 23, false, mouseX, mouseY);
            if (recommendation != null) {
                String total = String.format(Locale.ROOT, "%s total  ·  %.1f pts",
                        clock(recommendation.totalMinutes()), recommendation.score());
                label(g, body, total, 675, 344, 12, ACCENT);
            }
        } else if (tour != null) {
            int over = MetroPlanner.walkMinutes(tour.metres()) - walkingLimit * 60;
            label(g, body, over > 0 ? "Over the limit by " + clock(over) : "Fits the " + walkingLimit + " h walk limit",
                    675, 341, 12, over > 0 ? ACCENT : MUTED);
        }

        List<Stop> stops = tour != null ? tour.stops() : building && sourceTour() == null ? customStops : List.of();
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            int y = 365 + i * 25;
            if (i + 1 < stops.size()) {
                g.stroke(LINE);
                g.strokeWeight(1);
                g.line(682, y + 4, 682, y + 21);
            }
            g.noStroke();
            g.fill(tour == null || fraction >= stop.fraction() ? ACCENT : LINE);
            g.circle(682, y, 8);
            label(g, body, stop.name(), 696, y + 5, 12, PAPER);
        }
        if (tour != null) {
            fillRect(g, 675, 501, 240, 3, LINE);
            fillRect(g, 675, 501, 240 * fraction, 3, ACCENT);
            label(g, mono, String.format(Locale.ROOT, "%.1f / %.1f km", fraction * tour.metres() / 1000,
                    tour.metres() / 1000), 675, 524, 12, MUTED);
            button(g, fraction >= 1 ? "Replay route" : (playing ? "Pause route" : "Resume route"),
                    675, 541, 240, 37, false, mouseX, mouseY);
        }
        label(g, body, "Drag to pan  ·  Scroll to zoom", 675, 600, 12, MUTED);
    }

    private static String clock(int minutes) {
        return String.format(Locale.ROOT, "%dh %02dm", minutes / 60, minutes % 60);
    }

    private static int tourX(int index) {
        return 675 + 124 * (index % 2);
    }

    private static int tourY(int index) {
        return 146 + 33 * (index / 2);
    }

    private static int timeX(int index) {
        return 752 + 33 * index;
    }

    private static int methodX(int index) {
        return 675 + 82 * index;
    }

    private void button(PGraphics g, String text, int x, int y, int w, int h, boolean active,
                        float mouseX, float mouseY) {
        boolean hovered = inside(mouseX, mouseY, x, y, w, h);
        fillRect(g, x, y, w, h, active ? ACCENT : (hovered ? 0xff35505d : 0xff243845));
        g.textAlign(PApplet.CENTER, PApplet.CENTER);
        label(g, body, text, x + w / 2f, y + h / 2f, 13, active ? PAGE : PAPER);
        g.textAlign(PApplet.LEFT, PApplet.BASELINE);
    }

    void mousePressed(float x, float y, int now) {
        if (inside(x, y, 675, 104, 116, 29) || inside(x, y, 799, 104, 116, 29)) {
            boolean next = x >= 799;
            if (building != next) {
                building = next;
                updatePlan(now);
            }
            return;
        }
        for (int i = 0; i < TIME_LIMITS.size(); i++) {
            if (inside(x, y, timeX(i), 302, TIME_BUTTON_WIDTH, 23)) {
                walkingLimit = TIME_LIMITS.get(i);
                if (mode != PlanMode.ALL) updatePlan(now);
                return;
            }
        }
        PlanMode[] methods = PlanMode.values();
        for (int i = 0; i < methods.length; i++) {
            if (inside(x, y, methodX(i), 220, 75, 25)) {
                mode = methods[i];
                updatePlan(now);
                return;
            }
        }
        if (mode != PlanMode.ALL && inside(x, y, 834, 329, 81, 23)) {
            rainPercent = rainPercent == 0 ? 80 : 0;
            updatePlan(now);
            return;
        }
        if (building) {
            if (inside(x, y, 675, 167, 51, 27)) {
                if (pendingWalk == null && !customStops.isEmpty()) {
                    customStops.remove(customStops.size() - 1);
                    clearCustomTour();
                }
                return;
            }
            if (inside(x, y, 732, 167, 51, 27)) {
                if (pendingWalk == null) {
                    customStops.clear();
                    clearCustomTour();
                }
                return;
            }
            if (inside(x, y, 790, 167, 125, 27)) {
                requestCustomRoute(now);
                return;
            }
        } else {
            for (int i = 0; i < tours.size(); i++) {
                if (inside(x, y, tourX(i), tourY(i), 116, 27)) {
                    select(i, now);
                    return;
                }
            }
        }
        if (currentTour() != null && inside(x, y, 675, 541, 240, 37)) toggle(now);
        else if (inside(x, y, 38, 560, 32, 30)) zoomAt(MAP_X + MAP_WIDTH / 2f, MAP_Y + MAP_HEIGHT / 2f, 1 / 1.3f);
        else if (inside(x, y, 74, 560, 32, 30)) zoomAt(MAP_X + MAP_WIDTH / 2f, MAP_Y + MAP_HEIGHT / 2f, 1.3f);
        else if (inside(x, y, 110, 560, 43, 30)) fit();
        else if (inside(x, y, MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT)) {
            dragging = true;
            dragMoved = false;
            pressX = x;
            pressY = y;
            dragX = x;
            dragY = y;
        }
    }

    void mouseDragged(float x, float y) {
        if (!dragging) return;
        if (!dragMoved && Math.hypot(x - pressX, y - pressY) < 5) return;
        dragMoved = true;
        panX += x - dragX;
        panY += y - dragY;
        limitPan();
        dragX = x;
        dragY = y;
    }

    void mouseReleased(float x, float y) {
        if (dragging && !dragMoved && building && pendingWalk == null
                && inside(x, y, MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT)) {
            addCustomStop(x, y);
        }
        dragging = false;
    }

    private void addCustomStop(float x, float y) {
        if (customStops.size() >= MAX_CUSTOM_STOPS) {
            customMessage = "Up to five stops. Use Undo or Clear.";
            return;
        }
        double lon = centerLon + (x - MAP_X - MAP_WIDTH / 2f - panX) / (mapScale * lonScale * zoom);
        double lat = centerLat - (y - MAP_Y - MAP_HEIGHT / 2f - panY) / (mapScale * zoom);
        Stop stop = nearbyLandmark(x, y);
        if (stop == null) {
            stop = new Stop("Map stop " + (customStops.size() + 1), new RouteMap.Point(lon, lat), 0);
        }
        for (Stop placed : customStops) {
            if (distance(stop.point(), placed.point()) * 111320 < 40) {
                customMessage = "Choose a different stop.";
                return;
            }
        }
        customStops.add(stop);
        clearCustomTour();
    }

    private Stop nearbyLandmark(float x, float y) {
        if (!inside(x, y, MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT)) return null;
        Stop nearest = null;
        double threshold = 9;
        for (Tour tour : tours) {
            for (Stop landmark : tour.stops()) {
                double pixels = Math.hypot(x - x(landmark.point()), y - y(landmark.point()));
                if (pixels < threshold) {
                    threshold = pixels;
                    nearest = landmark;
                }
            }
        }
        return nearest;
    }

    private void clearCustomTour() {
        customTour = null;
        recommendedTour = null;
        recommendation = null;
        planMessage = mode == PlanMode.ALL ? "" : "Route your stops first.";
        progress = 0;
        customMessage = "";
    }

    private void requestCustomRoute(int now) {
        if (pendingWalk != null || now - lastRequest < 1000) return;
        if (customStops.size() < 2) {
            customMessage = "Place at least two stops first.";
            return;
        }
        List<RouteMap.Stop> stops = new ArrayList<>();
        for (Stop stop : customStops) {
            stops.add(new RouteMap.Stop(Integer.toString(stops.size() + 1), stop.name(), stop.point()));
        }
        lastRequest = now;
        customMessage = "";
        pendingWalk = walkingClient.fetch(stops);
    }

    private void finishCustomRoute(int now) {
        if (pendingWalk == null || !pendingWalk.isDone()) return;
        try {
            customTour = customTour(pendingWalk.join());
            customMessage = "Walking paths in your stop order";
            if (building) updatePlan(now);
        } catch (CompletionException failure) {
            customMessage = "Routing unavailable. Try a saved walk.";
            System.err.println("Custom walk: " + failure.getMessage());
        } catch (IllegalArgumentException failure) {
            customMessage = "Choose stops closer to a road or trail.";
            System.err.println("Custom walk: " + failure.getMessage());
        } finally {
            pendingWalk = null;
        }
    }

    private Tour customTour(RouteMap.Route walk) {
        List<RouteMap.Point> path = walk.paths().get(0);
        double[] cumulative = distances(path);
        double total = cumulative[cumulative.length - 1];
        if (total <= 0) throw new IllegalArgumentException("The stops share one location");
        List<Stop> stops = new ArrayList<>();
        int previous = 0;
        for (RouteMap.Stop requested : walk.stops()) {
            int index = previous;
            double closest = distance(requested.point(), path.get(index));
            for (int i = previous + 1; i < path.size(); i++) {
                double candidate = distance(requested.point(), path.get(i));
                if (candidate < closest) {
                    closest = candidate;
                    index = i;
                }
            }
            if (closest * 111320 > 350) {
                throw new IllegalArgumentException("A stop is too far from a walkable path");
            }
            stops.add(new Stop(requested.name(), path.get(index), cumulative[index] / total));
            previous = index;
        }
        return new Tour("Custom walk", walk.metres(), stops, path, cumulative);
    }

    void mouseWheel(float x, float y, float direction) {
        if (inside(x, y, MAP_X, MAP_Y, MAP_WIDTH, MAP_HEIGHT)) {
            zoomAt(x, y, (float) Math.pow(1.18, -direction));
        }
    }

    void keyPressed(char key, int now) {
        switch (key) {
            case '1' -> select(0, now);
            case '2' -> select(1, now);
            case '3' -> select(2, now);
            case '4' -> select(3, now);
            case ' ' -> { if (currentTour() != null) toggle(now); }
            case '0' -> fit();
            default -> { }
        }
    }

    private void select(int index, int now) {
        building = false;
        selected = index;
        updatePlan(now);
    }

    private void restart(int now) {
        progress = 0;
        playing = true;
        resumeClock(now);
    }

    private void toggle(int now) {
        if (progress >= 1) progress = 0;
        playing = !playing;
        resumeClock(now);
    }

    private void fit() {
        zoom = 1;
        panX = 0;
        panY = 0;
    }

    private void zoomAt(float x, float y, float factor) {
        float next = PApplet.constrain(zoom * factor, 1, 4);
        float ratio = next / zoom;
        float offsetX = x - MAP_X - MAP_WIDTH / 2f;
        float offsetY = y - MAP_Y - MAP_HEIGHT / 2f;
        panX = offsetX - (offsetX - panX) * ratio;
        panY = offsetY - (offsetY - panY) * ratio;
        zoom = next;
        limitPan();
    }

    private void limitPan() {
        float limitX = MAP_WIDTH * (zoom - 1) / 2;
        float limitY = MAP_HEIGHT * (zoom - 1) / 2;
        panX = PApplet.constrain(panX, -limitX, limitX);
        panY = PApplet.constrain(panY, -limitY, limitY);
    }

    private static boolean inside(float x, float y, int left, int top, int w, int h) {
        return x >= left && y >= top && x < left + w && y < top + h;
    }

    private float x(RouteMap.Point point) {
        return MAP_X + MAP_WIDTH / 2f + panX + (float) ((point.lon() - centerLon) * lonScale * mapScale * zoom);
    }

    private float y(RouteMap.Point point) {
        return MAP_Y + MAP_HEIGHT / 2f + panY + (float) ((centerLat - point.lat()) * mapScale * zoom);
    }

    private void drawLine(PGraphics g, List<RouteMap.Point> points) {
        g.beginShape();
        vertices(g, points);
        g.endShape();
    }

    private void vertices(PGraphics g, List<RouteMap.Point> points) {
        for (RouteMap.Point point : points) g.vertex(x(point), y(point));
    }

    private static void label(PGraphics g, PFont font, String text, float x, float y, float size, int color) {
        g.fill(color);
        g.textFont(font, size);
        g.text(text, x, y);
    }

    private static void fillRect(PGraphics g, float x, float y, float w, float h, int color) {
        g.noStroke();
        g.fill(color);
        g.rect(x, y, w, h);
    }
}
