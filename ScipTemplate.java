import com.google.ortools.Loader;
import com.google.ortools.linearsolver.MPConstraint;
import com.google.ortools.linearsolver.MPObjective;
import com.google.ortools.linearsolver.MPSolver;
import com.google.ortools.linearsolver.MPVariable;
import java.util.ArrayList;
import java.util.List;

public final class ScipTemplate {
    private ScipTemplate() { }

    public record Selection(MPSolver.ResultStatus status, List<Integer> indices) { }

    public static Selection solve(List<Activity> catalog, double[] scores, int budget,
                                  int minutes, int maxActivities) {
        if (catalog.size() != scores.length) {
            throw new IllegalArgumentException("There must be one score for every activity");
        }
        if (budget < 0 || minutes < 0 || maxActivities < 1) {
            throw new IllegalArgumentException("Use nonnegative limits and allow at least one activity");
        }
        MPSolver solver = openScip();
        try {
            MPVariable[] picked = new MPVariable[catalog.size()];
            MPConstraint costLimit = solver.makeConstraint(0, budget, "budget");
            MPConstraint timeLimit = solver.makeConstraint(0, minutes, "time");
            MPConstraint countLimit = solver.makeConstraint(1, maxActivities, "activity count");
            MPObjective objective = solver.objective();

            // Here's the budget row worked out. Each choice adds either its cost or zero.
            for (int i = 0; i < catalog.size(); i++) {
                Activity activity = catalog.get(i);
                picked[i] = solver.makeIntVar(0, 1, "pick_" + i);
                costLimit.setCoefficient(picked[i], activity.costUsd());
                countLimit.setCoefficient(picked[i], 1);
            }

            addStudentCoefficients(timeLimit, objective, picked, catalog, scores);
            objective.setMaximization();
            MPSolver.ResultStatus status = solver.solve();
            List<Integer> indices = new ArrayList<>();
            // Only read variable values when SCIP has a solution to give us.
            if (status == MPSolver.ResultStatus.OPTIMAL || status == MPSolver.ResultStatus.FEASIBLE) {
                for (int i = 0; i < picked.length; i++) {
                    if (picked[i].solutionValue() > 0.5) {
                        indices.add(i);
                    }
                }
            }
            return new Selection(status, List.copyOf(indices));
        } finally {
            solver.delete();
        }
    }

    private static void addStudentCoefficients(MPConstraint timeLimit, MPObjective objective,
                                               MPVariable[] picked, List<Activity> catalog,
                                               double[] scores) {
        // TODO (4): Follow the budget example. Each selected activity uses some minutes
        // and contributes its adjusted score. Once both rows are filled in, remove this throw.
        throw new UnsupportedOperationException("Milestone 4: finish the time and score coefficients");
    }

    static String checkInstallation() {
        MPSolver solver = openScip();
        try {
            // This one-choice check just tells us whether the solver works on this machine.
            MPVariable choice = solver.makeIntVar(0, 1, "choice");
            solver.objective().setCoefficient(choice, 1);
            solver.objective().setMaximization();
            if (solver.solve() != MPSolver.ResultStatus.OPTIMAL || choice.solutionValue() < 0.5) {
                throw new IllegalStateException("SCIP did not solve the installation check");
            }
            return solver.solverVersion();
        } finally {
            solver.delete();
        }
    }

    private static MPSolver openScip() {
        Loader.loadNativeLibraries();
        MPSolver solver = MPSolver.createSolver("SCIP");
        if (solver == null) {
            throw new IllegalStateException("SCIP is not available in this OR-Tools build");
        }
        return solver;
    }
}
