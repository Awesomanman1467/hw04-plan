import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import processing.core.PApplet;
import processing.event.MouseEvent;

public final class TripView extends PApplet {
    private static final int INK = 0xff16283b;
    private static final int MUTED = 0xff51657a;
    private static final int GREEDY = 0xff295db0;
    private static final int EXACT = 0xff00785f;
    private static final int REFRESH_X = 419, REFRESH_Y = 151, REFRESH_W = 149, REFRESH_H = 36;
    private static final LocalDateTime SAVED_HOUR = LocalDateTime.parse("2026-11-09T14:00");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);

    // These numbers are from the handout's four activities, with dry weather and 120 minutes.
    // The sample lets you check the chart before your planner is ready.
    private static final int[] SAMPLE_BUDGETS = {20, 30, 40};
    private static final float[] SAMPLE_GREEDY = {9, 11, 11};
    private static final float[] SAMPLE_EXACT = {9, 14, 14};

    private record WeatherDisplay(WeatherClient.Forecast forecast, WeatherClient.Hour hour,
                                  String message, boolean loading) { }

    private final WeatherClient weatherClient = new WeatherClient();
    private final WalkingClient walkingClient = new WalkingClient();
    private volatile WeatherDisplay weather = new WeatherDisplay(null, null, "", false);
    private RouteMap routeMap;
    private RouteMap.Route route;
    private RouteMap.Route liveRoute;
    private RouteMap.Route requestedRoute;
    private CompletableFuture<RouteMap.Route> routeRefresh;
    private long lastRouteRequest = System.nanoTime() - 1_000_000_000L;
    private boolean showMap = true;
    private boolean showMetro;
    private MetroExplorer metro;
    private String routeTitle = "Your route";
    private String routeMessage = "";
    private int routeColor = GREEDY;

    public static void main(String[] args) {
        PApplet.main(TripView.class.getName());
    }

    @Override
    public void settings() {
        size(940, 660, JAVA2D);
    }

    @Override
    public void setup() {
        surface.setTitle("CSCI 2081 HW4 - Route Map");
        textFont(createFont("SansSerif", 16));
        frameRate(20);
        useSavedWeather();
        loadRouteMap();
    }

    @Override
    public void draw() {
        finishRouteRefresh();
        if (showMetro) {
            metro.draw(g, millis(), mouseX, mouseY);
            return;
        }
        background(0xffedf2f7);
        label("CSCI 2081  /  HOMEWORK 4", 32, 40, 12, GREEDY);
        label("Weather-aware day trip", 32, 82, 32, INK);
        label("Minneapolis  /  starter preview", 34, 105, 15, MUTED);
        label(showMap ? "Viewing route map" : "Viewing score chart", 690, 66, 15, INK);
        label("M  Map     C  Chart", 690, 91, 14, MUTED);
        noStroke();
        fill(0xffe2eaf4);
        rect(754, 29, 154, 24, 5);
        label("Twin Cities   T", 780, 46, 12, GREEDY);

        if (showMap) {
            drawRouteMap();
        } else {
            drawSampleChart();
        }
        drawStops();
        drawWeather(weather);
        label("Streets: MetroGIS. Walking paths: FOSSGIS OSRM and © OpenStreetMap contributors (openstreetmap.org/copyright).",
                32, 623, 12, MUTED);
        label("Fix the map", 822, 623, 12, GREEDY);
        label("Teaching data for activity costs and time. Forecast: Open-Meteo (open-meteo.com).",
                32, 643, 12, MUTED);
    }

    private void drawRouteMap() {
        panel(32, 128, 560, 474);
        label("DOWNTOWN MINNEAPOLIS", 56, 158, 12, GREEDY);
        label(routeTitle, 56, 188, 24, INK);
        drawRefreshButton();
        RouteMap.Route shown = liveRoute == null ? route : liveRoute;
        if (shown != null) {
            routeMap.draw(this, shown, routeColor, 48, 206, 528, 330);
            String source = liveRoute == null ? "saved" : "live";
            label(String.format(Locale.ROOT, "%.2f km %s walking path", shown.metres() / 1000, source),
                    56, 560, 15, INK);
        }
        label(routeMessage, 56, 584, 13, MUTED);
    }

    private void drawRefreshButton() {
        boolean enabled = canRefreshRoute();
        noStroke();
        fill(enabled ? GREEDY : 0xffe2eaf2);
        rect(REFRESH_X, REFRESH_Y, REFRESH_W, REFRESH_H, 8);
        textAlign(CENTER, CENTER);
        label(routeRefresh == null ? "Refresh route" : "Refreshing…",
                REFRESH_X + REFRESH_W / 2f, REFRESH_Y + REFRESH_H / 2f - 1,
                14, enabled ? 0xffffffff : MUTED);
        textAlign(LEFT, BASELINE);
    }

    @Override
    public void mousePressed() {
        if (showMetro) {
            if (mouseX >= 764 && mouseX < 915 && mouseY >= 40 && mouseY < 72) {
                showMetro = false;
                showMap = true;
            } else {
                metro.mousePressed(mouseX, mouseY, millis());
            }
            return;
        }
        if (mouseX >= 754 && mouseX < 908 && mouseY >= 29 && mouseY < 53) {
            openMetro();
            return;
        }
        if (showMap && mouseX >= REFRESH_X && mouseX < REFRESH_X + REFRESH_W
                && mouseY >= REFRESH_Y && mouseY < REFRESH_Y + REFRESH_H && canRefreshRoute()) {
            requestedRoute = route;
            lastRouteRequest = System.nanoTime();
            routeMessage = "Fetching a walking path for these stops…";
            routeRefresh = walkingClient.fetch(route.stops());
        } else if (mouseX >= 818 && mouseX < 908 && mouseY >= 608 && mouseY < 629) {
            link("https://www.openstreetmap.org/fixthemap");
        }
    }

    @Override
    public void mouseDragged() {
        if (showMetro) metro.mouseDragged(mouseX, mouseY);
    }

    @Override
    public void mouseReleased() {
        if (metro != null) metro.mouseReleased(showMetro ? mouseX : -1, mouseY);
    }

    @Override
    public void mouseWheel(MouseEvent event) {
        if (showMetro) metro.mouseWheel(mouseX, mouseY, event.getCount());
    }

    private void openMetro() {
        try {
            if (metro == null) metro = MetroExplorer.load(this);
            metro.resumeClock(millis());
            showMetro = true;
        } catch (IOException | RuntimeException ex) {
            routeMessage = "Twin Cities map unavailable.";
            showMap = true;
            System.err.println("Twin Cities explorer: " + ex.getMessage());
        }
    }

    private boolean canRefreshRoute() {
        return route != null && route.stops().size() >= 2 && routeRefresh == null
                && System.nanoTime() - lastRouteRequest >= 1_000_000_000L;
    }

    private void finishRouteRefresh() {
        if (routeRefresh == null || !routeRefresh.isDone()) return;
        try {
            // The user may have picked different stops while the request was in flight.
            if (route == requestedRoute) {
                liveRoute = routeRefresh.join();
                routeMessage = "Updated from the walking API. R reloads route.txt.";
            }
        } catch (CompletionException ex) {
            liveRoute = null;
            routeMessage = "Live route unavailable. Showing the saved path.";
            System.err.println("Live walking route: " + ex.getCause());
        } finally {
            routeRefresh = null;
            requestedRoute = null;
        }
    }

    private void drawStops() {
        panel(612, 128, 296, 244);
        label("VISIT ORDER", 636, 158, 12, routeColor);
        if (route != null) {
            for (int i = 0; i < route.stops().size(); i++) {
                RouteMap.Stop stop = route.stops().get(i);
                float y = 192 + i * 29;
                label(Integer.toString(i + 1), 636, y, 15, routeColor);
                label(stop.name(), 660, y, 14, INK);
            }
        }
        label("G  Greedy example     E  Exact example", 636, 323, 13, INK);
        label("R  Reload the order from route.txt", 636, 348, 13, MUTED);
    }

    private void loadRouteMap() {
        try {
            routeMap = RouteMap.load();
            showRoute(List.of("A", "D"), "Greedy example", GREEDY);
            reloadRouteFile();
        } catch (IOException | IllegalArgumentException ex) {
            routeMessage = "Could not load the saved Minneapolis map.";
            System.err.println(ex.getMessage());
        }
    }

    private void reloadRouteFile() {
        if (routeMap == null) return;
        try {
            setRoute(RouteMap.readStopOrder(Files.readString(Path.of("data", "route.txt"))));
        } catch (IOException ex) {
            routeMessage = "Couldn't read data/route.txt. The previous route is still shown.";
            showMap = true;
        } catch (IllegalArgumentException ex) {
            routeMessage = ex.getMessage() + " The previous route is still shown.";
            showMap = true;
        }
    }

    public void setRoute(List<String> orderedActivityIds) {
        // TODO (5): Once your planner is ready, pass its selected IDs here in visit order.
        showRoute(orderedActivityIds, "Your route", GREEDY);
    }

    private void showRoute(List<String> ids, String title, int color) {
        route = routeMap.routeFor(ids);
        liveRoute = null;
        routeTitle = title;
        routeColor = color;
        routeMessage = route.stops().size() < 2 ? "Add a second stop to refresh a walking path."
                : "Walking distance is for display; the solver uses activity minutes.";
        showMap = true;
    }

    private void drawSampleChart() {
        panel(32, 128, 560, 474);
        label("SAMPLE RESULTS  /  DRY FORECAST", 56, 158, 12, GREEDY);
        label("Score by budget", 56, 191, 24, INK);
        swatch(56, 210, GREEDY);
        label("Greedy", 76, 222, 14, INK);
        swatch(146, 210, EXACT);
        label("Exact", 166, 222, 14, INK);

        textAlign(RIGHT, BASELINE);
        for (int score = 0; score <= 16; score += 4) {
            float y = yForScore(score);
            stroke(0xffdbe4ee);
            line(90, y, 560, y);
            label(Integer.toString(score), 78, y + 4, 12, MUTED);
        }
        textAlign(CENTER, BASELINE);
        // TODO (5): Use your experiment rows here and add the weather-sensitivity chart.
        // For this chart, pick rows with the same forecast so only the budget changes.
        for (int i = 0; i < SAMPLE_BUDGETS.length; i++) {
            float x = 163 + i * 153;
            bar(x - 40, SAMPLE_GREEDY[i], GREEDY);
            bar(x + 4, SAMPLE_EXACT[i], EXACT);
            label("$" + SAMPLE_BUDGETS[i], x, 528, 14, INK);
        }
        textAlign(LEFT, BASELINE);
        label("Four activities  /  120 minutes  /  up to 3 choices", 56, 574, 13, MUTED);
    }

    private void drawWeather(WeatherDisplay shown) {
        panel(612, 388, 296, 214);
        label("FORECAST PREVIEW", 636, 418, 12, GREEDY);
        if (shown.hour() != null) {
            WeatherClient.Hour hour = shown.hour();
            label(String.format(Locale.ROOT, "%.0f%%", hour.precipitationPercent()), 636, 459, 34, INK);
            label(shown.forecast().source(), 732, 444, 14, EXACT);
            label("Chance of precipitation", 732, 463, 12, MUTED);
            label(CLOCK.format(hour.time()) + "  Chicago time", 636, 490, 14, INK);
        }
        label(shown.message(), 636, 516, 13, MUTED);
        label("L  Live weather      S  Saved example", 636, 550, 13, INK);
        label("Weather preview does not change the route.", 636, 577, 12, MUTED);
    }

    @Override
    public void keyPressed() {
        char pressed = Character.toLowerCase(key);
        if (pressed == 't') {
            openMetro();
            return;
        }
        if (showMetro) {
            if (pressed != 'm' && pressed != 'c') {
                metro.keyPressed(pressed, millis());
                return;
            }
            showMetro = false;
        }
        switch (Character.toLowerCase(key)) {
            case 'm' -> { showMap = true; return; }
            case 'c' -> { showMap = false; return; }
            case 'r' -> { reloadRouteFile(); return; }
            case 'g' -> {
                if (routeMap != null) showRoute(List.of("A", "D"), "Greedy example", GREEDY);
                return;
            }
            case 'e' -> {
                if (routeMap != null) showRoute(List.of("B", "C"), "Exact example", EXACT);
                return;
            }
            default -> { }
        }
        if (weather.loading()) {
            return;
        }
        if (key == 's' || key == 'S') {
            useSavedWeather();
        } else if (key == 'l' || key == 'L') {
            fetchLiveWeather();
        }
    }

    private void useSavedWeather() {
        try {
            WeatherClient.Forecast saved = weatherClient.readSaved();
            weather = new WeatherDisplay(saved, saved.hourAt(SAVED_HOUR), "Saved teaching data", false);
        } catch (IOException ex) {
            System.err.println(ex.getMessage());
            weather = new WeatherDisplay(null, null, "Could not read the saved example.", false);
        }
    }

    private void fetchLiveWeather() {
        WeatherDisplay previous = weather;
        weather = new WeatherDisplay(previous.forecast(), previous.hour(), "Fetching Minneapolis weather…", true);
        // Make the request off the drawing thread so the window stays responsive.
        Thread request = new Thread(() -> {
            try {
                WeatherClient.Forecast live = weatherClient.readLive();
                LocalDateTime now = LocalDateTime.now(live.zone());
                WeatherClient.Hour hour = live.hours().stream()
                        .filter(row -> !row.time().isBefore(now) && row.precipitationPercent() != null)
                        .findFirst().orElseThrow(() -> new IOException("No usable upcoming forecast hour"));
                weather = new WeatherDisplay(live, hour, "Updated from Open-Meteo", false);
            } catch (IOException | InterruptedException ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                System.err.println("Live weather: " + ex.getMessage());
                weather = new WeatherDisplay(previous.forecast(), previous.hour(),
                        "Live weather unavailable. Try S.", false);
            }
        }, "Open-Meteo request");
        request.setDaemon(true);
        request.start();
    }

    private float yForScore(float score) {
        return map(score, 0, 16, 504, 248);
    }

    private void bar(float x, float score, int color) {
        float top = yForScore(score);
        noStroke();
        fill(color);
        rect(x, top, 36, 504 - top, 4, 4, 0, 0);
        label(nf(score, 0, 0), x + 18, top - 8, 13, color);
    }

    private void panel(float x, float y, float w, float h) {
        noStroke();
        fill(0xffffffff);
        rect(x, y, w, h, 14);
    }

    private void swatch(float x, float y, int color) {
        noStroke();
        fill(color);
        rect(x, y, 12, 12, 3);
    }

    private void label(String text, float x, float y, int size, int color) {
        fill(color);
        textSize(size);
        text(text, x, y);
    }
}
