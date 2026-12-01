package transport.optimization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import transport.model.Bus;
import transport.model.City;
import transport.model.Route;
import transport.model.RouteSegment;

class LocalSearchOptimizerTest {

  private static final City KYIV = new City("K", "Kyiv", 50.4501, 30.5234);
  private static final City ZHYTOMYR = new City("Z", "Zhytomyr", 50.2547, 28.6587);

  private static final Route K_Z =
      new Route(
          1, "K-Z", List.of(new RouteSegment(KYIV, ZHYTOMYR, 120, Duration.ofMinutes(120))));
  private static final CityGraph GRAPH = CityGraph.fromRoutes(List.of(K_Z));
  private static final ScheduleConstraints CONSTRAINTS =
      new ScheduleConstraints(Duration.ofMinutes(30), Duration.ofHours(10), 60);
  private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

  private final CostFunction cost = new WeightedCostFunction();
  private final ScheduleOptimizer greedy = new GreedyOptimizer(cost);
  private final List<TripDemand> demands = new ArrayList<>();
  private final List<Bus> buses = new ArrayList<>();

  private static LocalDateTime at(String time) {
    return LocalDateTime.of(DAY, LocalTime.parse(time));
  }

  private void trip(String id, String time, int flex, int passengers) {
    demands.add(
        new TripDemand(id, K_Z, at(time), Duration.ofMinutes(flex), 1, passengers, 0));
  }

  private void bus(String id, int seats) {
    buses.add(new Bus(id, "Setra", seats, 1500, "K"));
  }

  private ProblemInstance problem() {
    return new ProblemInstance(GRAPH, buses, demands, CONSTRAINTS);
  }

  static List<ExperimentSize> sizes() {
    return ExperimentSize.ALL;
  }

  @Test
  void movesTripToSmallerBus() {
    trip("t1", "08:00", 0, 20);
    bus("big", 50);
    bus("small", 25);
    OptimizationResult start = greedy.optimize(problem());
    OptimizationResult result =
        new LocalSearchOptimizer(greedy, cost, 10).optimize(problem());

    assertThat(start.schedule().assignmentOf("t1").orElseThrow().busId()).isEqualTo("big");
    assertThat(result.schedule().assignmentOf("t1").orElseThrow().busId()).isEqualTo("small");
    assertThat(result.cost()).isCloseTo(start.cost() - 0.2 * 25, within(1e-9));
  }

  @Test
  void placesTripsLeftOutByStart() {
    trip("t1", "08:00", 0, 20);
    trip("t2", "09:00", 0, 20);
    bus("b1", 50);
    bus("b2", 50);
    ScheduleOptimizer nothing =
        new ScheduleOptimizer() {
          @Override
          public OptimizationResult optimize(ProblemInstance p) {
            Schedule empty = new Schedule(p.demands().stream().map(TripDemand::id).toList());
            return new OptimizationResult(
                empty, 0, Duration.ZERO, ScheduleMetrics.of(empty, p));
          }

          @Override
          public String name() {
            return "nothing";
          }
        };

    Schedule schedule = new LocalSearchOptimizer(nothing, cost, 10).optimize(problem()).schedule();

    assertThat(schedule.unassignedDemandIds()).isEmpty();
  }

  @Test
  void zeroPassesKeepStartSchedule() {
    trip("t1", "08:00", 0, 20);
    bus("big", 50);
    bus("small", 25);
    Schedule schedule = new LocalSearchOptimizer(greedy, cost, 0).optimize(problem()).schedule();

    assertThat(schedule.assignmentOf("t1").orElseThrow().busId()).isEqualTo("big");
  }

  @Test
  void negativePassesAreRejected() {
    assertThatThrownBy(() -> new LocalSearchOptimizer(greedy, cost, -1))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void noTripsGiveEmptySchedule() {
    bus("b1", 50);
    OptimizationResult result = new LocalSearchOptimizer(greedy, cost, 10).optimize(problem());

    assertThat(result.schedule().usedBusIds()).isEmpty();
    assertThat(result.cost()).isZero();
  }

  @Test
  void coversMoreTripsThanGreedyOnGeneratedInstance() {
    ProblemInstance problem = new InstanceGenerator(1).generate(ExperimentSize.S4);
    OptimizationResult start = greedy.optimize(problem);
    OptimizationResult result = new LocalSearchOptimizer(greedy, cost, 20).optimize(problem);

    assertThat(result.cost()).isLessThan(start.cost());
    assertThat(result.metrics().unassigned()).isLessThan(start.metrics().unassigned());
  }

  @ParameterizedTest
  @MethodSource("sizes")
  void neverWorseThanStartAndStaysConflictFree(ExperimentSize size) {
    ScheduleOptimizer search = new LocalSearchOptimizer(greedy, cost, 5);
    for (long seed = 1; seed <= 3; seed++) {
      ProblemInstance problem = new InstanceGenerator(seed).generate(size);
      OptimizationResult start = greedy.optimize(problem);
      OptimizationResult result = search.optimize(problem);

      assertThat(result.cost()).isLessThanOrEqualTo(start.cost());
      assertThat(result.cost()).isCloseTo(cost.evaluate(result.schedule(), problem), within(1e-6));
      assertThat(result.metrics().conflicts()).isZero();
    }
  }
}
