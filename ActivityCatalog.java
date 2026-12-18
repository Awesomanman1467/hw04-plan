import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class ActivityCatalog {
    private ActivityCatalog() { }

    static List<String> readRows(String filename) throws IOException {
        return Files.readAllLines(Path.of("data", filename));
    }

    public static List<Activity> loadActivities(String filename) throws IOException {
        List<String> rows = readRows(filename);
        // TODO (1): Start at index 1 to skip the header. Split each row with split(",", -1).
        // Check the fields and look through the activities already added for a repeated ID.
        // Add valid activities to an ArrayList in file order. Report the row number for errors.
        throw new UnsupportedOperationException("Milestone 1: build the activity list");
    }
}
