import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class MetroPlanner {
    static final double WALK_SPEED_KMH = 4.5;

    record Recommendation(List<Integer> stopIndices, int lastStop, int walkMinutes,
                          int visitMinutes, double score) {
        int totalMinutes() {
            return walkMinutes + visitMinutes;
        }
    }

    private MetroPlanner() { }

    static int walkMinutes(double metres) {
        return (int) Math.ceil(metres * 60 / (1000 * WALK_SPEED_KMH));
    }

    // These are teaching inputs for sightseeing stops, not live ratings.
    static Activity activityFor(int index, String name) {
        return switch (name) {
            case "Wayzata Depot" -> new Activity("" + index, name, "sightseeing", 0, 30, 6, 0.35);
            case "Excelsior Commons", "Lowell Park, Stillwater" ->
                    new Activity("" + index, name, "sightseeing", 0, 45, 9, 1);
            case "Minnesota State Capitol", "Saint Paul Union Depot", "Northrop, University of Minnesota" ->
                    new Activity("" + index, name, "sightseeing", 0, 30, 7, 0);
            default -> new Activity("" + index, name, "sightseeing", 0, 30, 5, 0.5);
        };
    }

    // A prefix is the part of the saved walking line from its start up to one candidate end.
    static Recommendation pick(List<Activity> candidates, List<Integer> walkingMinutes,
                               int limitMinutes, WeatherClient.Forecast forecast,
                               WeatherClient.Hour hour, boolean useScip) throws IOException {
        double[] scores = TripPlanner.scoreCatalog(candidates, forecast, hour.time());
        Recommendation best = null;
        for (int end = 0; end < candidates.size(); end++) {
            int visitTime = limitMinutes - walkingMinutes.get(end);
            if (visitTime < 1) continue;

            List<Activity> prefix = candidates.subList(0, end + 1);
            double[] prefixScores = new double[prefix.size()];
            for (int i = 0; i < prefixScores.length; i++) {
                prefixScores[i] = scores[i];
            }
            // The optional explorer has no ticket costs. The remaining budget is minutes.
            TripPlanner.PlanResult plan = useScip
                    ? TripPlanner.exact(prefix, prefixScores, 0, visitTime, prefix.size())
                    : TripPlanner.greedy(prefix, prefixScores, 0, visitTime, prefix.size());
            if (plan.activities().isEmpty()) continue;

            List<Integer> visited = new ArrayList<>();
            int last = 0;
            // Report stops in walking order, even if greedy selected them in score order.
            for (int i = 0; i < prefix.size(); i++) {
                if (plan.activities().contains(prefix.get(i))) {
                    visited.add(i + 1);
                    last = i;
                }
            }
            Recommendation result = new Recommendation(List.copyOf(visited), last + 1,
                    walkingMinutes.get(last), plan.minutes(), plan.score());
            if (best == null || result.score() > best.score() + 1e-9
                    || (Math.abs(result.score() - best.score()) <= 1e-9
                        && result.totalMinutes() < best.totalMinutes())) {
                best = result;
            }
        }
        return best;
    }
}
