import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
import processing.data.JSONObject;

final class WalkingClient {
    private static final String FOOT_ROUTE = "https://routing.openstreetmap.de/routed-foot/route/v1/driving/";
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    CompletableFuture<RouteMap.Route> fetch(List<RouteMap.Stop> stops) {
        // Send the stops in visit order. OSRM wants longitude first, then latitude.
        String coordinates = stops.stream()
                .map(stop -> stop.point().lon() + "," + stop.point().lat())
                .collect(Collectors.joining(";"));
        URI uri = URI.create(FOOT_ROUTE + coordinates + "?overview=full&geometries=geojson");
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json")
                .header("User-Agent", "CSCI2081-HW4/1.0 classroom route preview")
                .GET().build();

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    try {
                        if (response.statusCode() != 200) {
                            throw new IOException("Walking API returned HTTP " + response.statusCode());
                        }
                        return parse(stops, response.body());
                    } catch (IOException ex) {
                        throw new CompletionException(ex);
                    }
                });
    }

    static RouteMap.Route parse(List<RouteMap.Stop> stops, String json) throws IOException {
        try {
            JSONObject response = JSONObject.parse(json);
            if (!"Ok".equals(response.getString("code"))) {
                throw new IOException("The walking API could not find a route");
            }
            JSONObject route = response.getJSONArray("routes").getJSONObject(0);
            JSONObject geometry = route.getJSONObject("geometry");
            if (!"LineString".equals(geometry.getString("type"))) {
                throw new IOException("Expected a walking line in the route response");
            }
            List<RouteMap.Point> path = RouteMap.points(geometry.getJSONArray("coordinates"));
            double metres = route.getDouble("distance");
            if (path.size() < 2 || !Double.isFinite(metres) || metres < 0
                    || path.stream().anyMatch(p -> !Double.isFinite(p.lon()) || Math.abs(p.lon()) > 180
                            || !Double.isFinite(p.lat()) || Math.abs(p.lat()) > 90)) {
                throw new IOException("The walking route has invalid coordinates or distance");
            }
            // OSRM returns one line for the whole walk. Keep the original stops for the numbered pins.
            return new RouteMap.Route(List.copyOf(stops), List.of(path), metres);
        } catch (RuntimeException ex) {
            throw new IOException("Could not read the walking route response", ex);
        }
    }
}
