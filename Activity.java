public record Activity(String id, String name, String category, int costUsd,
                       int durationMinutes, double baseScore, double weatherSensitivity) {

    public double adjustedScore(double precipitationProbability) {
        // TODO (2): Use the chance as a fraction from 0 to 1. Keep the original score
        // so the same activity can be used again with a different forecast.
        throw new UnsupportedOperationException("Milestone 2: calculate the adjusted score");
    }
}
