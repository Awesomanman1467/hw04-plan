import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import processing.data.JSONArray;
import processing.data.JSONObject;

public final class WeatherClient {
    public static final URI MINNEAPOLIS = URI.create(
            "https://api.open-meteo.com/v1/forecast?latitude=44.9778&longitude=-93.2650"
            + "&hourly=temperature_2m,precipitation_probability&forecast_days=3"
            + "&timezone=America%2FChicago");

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    public record Hour(LocalDateTime time, Double precipitationPercent, Double temperatureC) { }

    public record Forecast(String source, ZoneId zone, List<Hour> hours) {
        public Forecast {
            hours = List.copyOf(hours);
        }

        public Hour hourAt(LocalDateTime time) throws IOException {
            for (Hour hour : hours) {
                if (hour.time().equals(time)) {
                    if (hour.precipitationPercent() == null) {
                        throw new IOException("No precipitation probability for " + time);
                    }
                    return hour;
                }
            }
            throw new IOException("The forecast has no row for " + time);
        }
    }

    public Forecast readSaved() throws IOException {
        try (InputStream in = WeatherClient.class.getResourceAsStream("/forecast.json")) {
            if (in == null) {
                throw new IOException("Could not find the saved forecast.json");
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), "Saved example");
        }
    }

    public Forecast readLive() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(MINNEAPOLIS)
                .timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<String> response = http.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Open-Meteo returned HTTP " + response.statusCode());
        }
        return parse(response.body(), "Live Open-Meteo");
    }

    static Forecast parse(String json, String source) throws IOException {
        try {
            JSONObject response = JSONObject.parse(json);
            ZoneId zone = ZoneId.of(response.getString("timezone"));
            JSONObject units = response.getJSONObject("hourly_units");
            if (!"%".equals(units.getString("precipitation_probability"))) {
                throw new IOException("Expected precipitation probability in percent");
            }
            JSONObject hourly = response.getJSONObject("hourly");
            JSONArray times = hourly.getJSONArray("time");
            JSONArray probabilities = hourly.getJSONArray("precipitation_probability");
            JSONArray temperatures = hourly.hasKey("temperature_2m")
                    ? hourly.getJSONArray("temperature_2m") : null;
            if (times.size() == 0 || times.size() != probabilities.size()
                    || (temperatures != null && times.size() != temperatures.size())) {
                throw new IOException("Weather values don't line up with their timestamps");
            }
            if (temperatures != null && !"°C".equals(units.getString("temperature_2m"))) {
                throw new IOException("Expected temperature in degrees Celsius");
            }

            List<Hour> hours = new ArrayList<>();
            // The API gives us parallel arrays. Pair up the values here so callers can't mix hours.
            for (int i = 0; i < times.size(); i++) {
                Double probability = numberAt(probabilities, i);
                if (probability != null && (probability < 0 || probability > 100)) {
                    throw new IOException("Precipitation probability is outside 0 to 100");
                }
                hours.add(new Hour(LocalDateTime.parse(times.getString(i)), probability,
                        temperatures == null ? null : numberAt(temperatures, i)));
            }
            return new Forecast(source, zone, hours);
        } catch (RuntimeException ex) {
            throw new IOException("Could not read the weather response: " + ex.getMessage(), ex);
        }
    }

    private static Double numberAt(JSONArray values, int i) throws IOException {
        if (values.isNull(i)) {
            return null; // A missing forecast is different from a zero percent chance.
        }
        double value = values.getDouble(i);
        if (!Double.isFinite(value)) {
            throw new IOException("Weather response contains an invalid number");
        }
        return value;
    }
}
