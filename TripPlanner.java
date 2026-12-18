import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public final class TripPlanner {
    private TripPlanner() { }

    public record PlanResult(String status, List<Activity> activities, int costUsd,
                             int minutes, double score) { }

    public static double[] scoreCatalog(List<Activity> catalog, WeatherClient.Forecast forecast,
                                        java.time.LocalDateTime selectedTime) throws IOException {
        WeatherClient.Hour hour = forecast.hourAt(selectedTime);
        // TODO (2): Turn hour.precipitationPercent() into a fraction and use it for every
        // activity. Return one score per activity, in the same order as the catalog.
        throw new UnsupportedOperationException("Milestone 2: score the catalog");
    }

    public static PlanResult greedy(List<Activity> catalog, double[] scores, int budget,
                                    int minutes, int maxActivities) {
        // TODO (3): Keep the remaining catalog indices in an ArrayList. Use a loop to find
        // the highest score, breaking ties by ID. Remove that index after trying it.
        // If the activity doesn't fit, skip it and keep looking. Keep the catalog order.
        throw new UnsupportedOperationException("Milestone 3: pick activities with greedy");
    }

    public static PlanResult exact(List<Activity> catalog, double[] scores, int budget,
                                   int minutes, int maxActivities) {
        ScipTemplate.Selection answer = ScipTemplate.solve(catalog, scores, budget, minutes, maxActivities);
        // TODO (4): Use answer.indices() to recover the chosen activities and recompute
        // the cost, time, and score. Keep answer.status() so the view can tell if a plan exists.
        throw new UnsupportedOperationException("Milestone 4: turn the solver answer into a plan");
    }

    public static void writeExperiments(Path output, List<Activity> catalog) throws IOException {
        // TODO (5): Run both methods at each budget and forecast. Write one row per method
        // and case to results.csv. Leave the score empty when there is no feasible plan.
        throw new UnsupportedOperationException("Milestone 5: save the experiment results");
    }
}
