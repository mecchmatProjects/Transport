package transport.optimization;

import java.time.Duration;
import java.util.Optional;

/**
 * Цільова функція з docs/math-model.md §6. Конфлікт штрафується так само, як непокритий рейс без
 * пріоритету, тож зіпсований розклад завжди гірший за чесно неповний.
 */
public final class WeightedCostFunction implements CostFunction {

  static final double PER_KM = 1;
  static final double PER_IDLE_MINUTE = 0.5;
  static final double PER_EMPTY_SEAT = 0.2;
  static final double PER_BUS = 300;
  static final double PER_UNASSIGNED = 10_000;
  static final double PER_DEVIATION_HOUR = 50;
  static final double PER_CONFLICT = 10_000;

  @Override
  public double evaluate(Schedule schedule, ProblemInstance problem) {
    ScheduleMetrics metrics = ScheduleMetrics.of(schedule, problem);
    int emptySeats = 0;
    long deviationMinutes = 0;
    int unassignedWeight = 0;
    for (TripDemand demand : problem.demands()) {
      Optional<Assignment> assignment = schedule.assignmentOf(demand.id());
      if (assignment.isEmpty()) {
        unassignedWeight += 1 + demand.priority();
        continue;
      }
      int seats = seatsOf(assignment.get().busId(), problem);
      emptySeats += Math.max(0, seats - demand.expectedPassengers());
      deviationMinutes +=
          Math.abs(
              Duration.between(demand.preferredDeparture(), assignment.get().departure())
                  .toMinutes());
    }
    return PER_KM * metrics.totalDistanceKm()
        + PER_IDLE_MINUTE * metrics.idleMinutes()
        + PER_EMPTY_SEAT * emptySeats
        + PER_BUS * metrics.busesUsed()
        + PER_UNASSIGNED * unassignedWeight
        + PER_DEVIATION_HOUR * deviationMinutes / 60.0
        + PER_CONFLICT * metrics.conflicts();
  }

  private static int seatsOf(String busId, ProblemInstance problem) {
    return problem.buses().stream()
        .filter(b -> b.getId().equals(busId))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("unknown bus " + busId))
        .getSeats();
  }
}
