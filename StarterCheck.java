import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

public final class StarterCheck {
    private StarterCheck() { }

    public static void main(String[] args) throws Exception {
        WeatherClient client = new WeatherClient();
        if (args.length == 1 && args[0].equals("--live")) {
            WeatherClient.Forecast live = client.readLive();
            WeatherClient.Hour usable = live.hours().stream()
                    .filter(hour -> hour.precipitationPercent() != null).findFirst()
                    .orElseThrow(() -> new IOException("No usable probability in the live response"));
            System.out.printf("Live Open-Meteo: %d hourly records (%s); %s = %.0f%%%n",
                    live.hours().size(), live.zone(), usable.time(), usable.precipitationPercent());
            return;
        }

        require(ActivityCatalog.readRows("activities-small.csv").size() == 5,
                "Expected a header and four activities in the practice CSV");
        require(ActivityCatalog.readRows("activities.csv").size() == 13,
                "Expected a header and 12 activities in the full CSV");
        System.out.println("CSV reader: four practice rows and 12 full-catalog rows");

        WeatherClient.Forecast saved = client.readSaved();
        WeatherClient.Hour savedHour = saved.hourAt(LocalDateTime.parse("2026-11-09T14:00"));
        require(savedHour.precipitationPercent() == 80.0, "Expected 80% in the saved example");
        System.out.println("Saved weather: matched 14:00 to 80% precipitation");

        // A missing probability must not sneak through as 0%.
        String sample = """
                {"timezone":"America/Chicago","hourly_units":{"precipitation_probability":"%"},
                 "hourly":{"time":["2026-11-09T14:00"],"precipitation_probability":[null]}}
                """;
        WeatherClient.Forecast missing = WeatherClient.parse(sample, "Missing-value check");
        try {
            missing.hourAt(savedHour.time());
            throw new IllegalStateException("Missing weather was accepted");
        } catch (IOException expected) {
            System.out.println("Weather validation: missing probability reported as unavailable");
        }
        try {
            WeatherClient.parse(sample.replace("[null]", "[0, 80]"), "Array-length check");
            throw new IllegalStateException("Weather arrays with different lengths were accepted");
        } catch (IOException expected) {
            System.out.println("Weather validation: mismatched arrays rejected");
        }

        RouteMap map = RouteMap.load();
        RouteMap.Route forward = map.routeFor(List.of("A", "D"));
        RouteMap.Route reordered = map.routeFor(RouteMap.readStopOrder("# My route\nD\nA\nB\n"));
        require(reordered.stops().stream().map(RouteMap.Stop::id).toList().equals(List.of("D", "A", "B")),
                "The map changed the visit order");
        require(reordered.paths().size() == 2 && reordered.metres() > forward.metres(),
                "Expected two saved walks for a three-stop route");
        require(reordered.paths().getFirst().getFirst()
                        .equals(forward.paths().getFirst().getLast()),
                "The saved walk did not reverse with the stop order");
        System.out.println("Route map: loaded saved streets and drew from ordered stop IDs");

        System.out.println("Solver check passed: " + ScipTemplate.checkInstallation());
        System.out.println("Starter checks passed. The assignment TODOs are separate from these checks.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
