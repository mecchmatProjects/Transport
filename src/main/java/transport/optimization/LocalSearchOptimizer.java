package transport.optimization;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import transport.model.Bus;

/**
 * Для кожного рейсу пробує всі автобуси і часи з вікна та лишає найдешевший варіант без
 * конфліктів, якщо він строго кращий за поточний. Проходи повторюються до {@code maxPasses}.
 */
public final class LocalSearchOptimizer implements ScheduleOptimizer {

  private static final double EPS = 1e-9;

  private final ScheduleOptimizer start;
  private final CostFunction cost;
  private final int maxPasses;
  private final ConflictChecker checker = new ConflictChecker();

  public LocalSearchOptimizer(ScheduleOptimizer start, CostFunction cost, int maxPasses) {
    this.start = Objects.requireNonNull(start, "start");
    this.cost = Objects.requireNonNull(cost, "cost");
    if (maxPasses < 0) {
      throw new IllegalArgumentException("maxPasses must be >= 0, got " + maxPasses);
    }
    this.maxPasses = maxPasses;
  }

  @Override
  public String name() {
    return "LocalSearch";
  }

  @Override
  public OptimizationResult optimize(ProblemInstance problem) {
    long started = System.nanoTime();
    Schedule schedule = start.optimize(problem).schedule().copy();
    double current = cost.evaluate(schedule, problem);
    for (int pass = 0; pass < maxPasses; pass++) {
      boolean improved = false;
      for (TripDemand demand : problem.demands()) {
        double better = improve(schedule, demand, current, problem);
        if (better < current) {
          current = better;
          improved = true;
        }
      }
      if (!improved) {
        break;
      }
    }
    Duration runtime = Duration.ofNanos(System.nanoTime() - started);
    return new OptimizationResult(
        schedule, current, runtime, ScheduleMetrics.of(schedule, problem));
  }

  private double improve(
      Schedule schedule, TripDemand demand, double current, ProblemInstance problem) {
    Assignment old = schedule.unassign(demand.id()).orElse(null);
    Assignment best = old;
    double bestCost = current;
    for (Bus bus : problem.buses()) {
      for (LocalDateTime departure : GreedyOptimizer.departures(demand)) {
        Assignment candidate = new Assignment(demand.id(), bus.getId(), departure);
        if (candidate.equals(old) || !checker.canAssign(schedule, candidate, problem)) {
          continue;
        }
        schedule.assign(candidate);
        double candidateCost = cost.evaluate(schedule, problem);
        schedule.unassign(demand.id());
        if (candidateCost < bestCost - EPS) {
          best = candidate;
          bestCost = candidateCost;
        }
      }
    }
    if (best != null) {
      schedule.assign(best);
    }
    return bestCost;
  }
}
