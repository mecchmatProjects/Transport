package transport.optimization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import transport.model.Bus;
import transport.model.City;
import transport.model.Route;
import transport.model.RouteSegment;

class WeightedCostFunctionTest {

  private static final City KYIV = new City("K", "Kyiv", 50.4501, 30.5234);
  private static final City ZHYTOMYR = new City("Z", "Zhytomyr", 50.2547, 28.6587);
  private static final City RIVNE = new City("R", "Rivne", 50.6199, 26.2516);

  // при 60 км/год підгін у хвилинах дорівнює кілометрам
  private static final Route K_Z = route(1, KYIV, ZHYTOMYR, 120, 120);
  private static final Route Z_K = route(2, ZHYTOMYR, KYIV, 120, 120);
  private static final Route R_Z = route(3, RIVNE, ZHYTOMYR, 60, 60);

  private static final CityGraph GRAPH = CityGraph.fromRoutes(List.of(K_Z, Z_K, R_Z));
  private static final ScheduleConstraints CONSTRAINTS =
      new ScheduleConstraints(Duration.ofMinutes(30), Duration.ofHours(10), 60);
  private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

  private final WeightedCostFunction cost = new WeightedCostFunction();
  private final List<TripDemand> demands = new ArrayList<>();
  private final List<Bus> buses = new ArrayList<>();
  private final List<Assignment> assignments = new ArrayList<>();

  private static Route route(int number, City from, City to, double km, int minutes) {
    return new Route(
        number, from.id() + "-" + to.id(),
        List.of(new RouteSegment(from, to, km, Duration.ofMinutes(minutes))));
  }

  private static LocalDateTime at(String time) {
    return LocalDateTime.of(DAY, LocalTime.parse(time));
  }

  private void trip(
      String id, Route route, String time, int flex, int priority, int passengers) {
    demands.add(
        new TripDemand(id, route, at(time), Duration.ofMinutes(flex), priority, passengers, 0));
  }

  private void bus(String id, String depot) {
    buses.add(new Bus(id, "Setra", 50, 1500, depot));
  }

  private void assign(String demandId, String busId, String time) {
    assignments.add(new Assignment(demandId, busId, at(time)));
  }

  private double evaluate() {
    ProblemInstance problem = new ProblemInstance(GRAPH, buses, demands, CONSTRAINTS);
    Schedule schedule = new Schedule(demands.stream().map(TripDemand::id).toList());
    assignments.forEach(schedule::assign);
    return cost.evaluate(schedule, problem);
  }

  @Test
  void mathModelExample() {
    trip("t1", K_Z, "08:00", 30, 1, 40);
    trip("t2", Z_K, "10:15", 30, 1, 35);
    trip("t3", R_Z, "10:30", 0, 1, 20);
    bus("b1", "K");
    bus("b2", "R");
    assign("t1", "b1", "08:00");
    assign("t2", "b1", "10:30");
    assign("t3", "b2", "10:30");

    assertThat(evaluate()).isEqualTo(923.5);
  }

  @Test
  void emptyScheduleCostsNothing() {
    bus("b1", "K");
    assertThat(evaluate()).isZero();
  }

  @Test
  void oneTripCountsKmEmptySeatsAndBus() {
    // 120 км, 30 порожніх місць, один автобус
    trip("t1", K_Z, "08:00", 0, 1, 20);
    bus("b1", "K");
    assign("t1", "b1", "08:00");

    assertThat(evaluate()).isCloseTo(120 + 0.2 * 30 + 300, within(1e-9));
  }

  @Test
  void deadheadFromDepotCountsKm() {
    // з Рівного до Києва 180 км порожнього перегону
    trip("t1", K_Z, "08:00", 0, 1, 20);
    bus("b1", "R");
    assign("t1", "b1", "08:00");

    assertThat(evaluate()).isCloseTo(120 + 180 + 0.2 * 30 + 300, within(1e-9));
  }

  @Test
  void idleCountsOnlyTimeAboveTurnaround() {
    // перший рейс закінчується о 10:00, розворот до 10:30, відправлення об 11:00: простій 30 хв
    trip("t1", K_Z, "08:00", 0, 1, 20);
    trip("t2", Z_K, "11:00", 0, 1, 20);
    bus("b1", "K");
    assign("t1", "b1", "08:00");
    assign("t2", "b1", "11:00");

    assertThat(evaluate()).isCloseTo(240 + 0.5 * 30 + 0.2 * 60 + 300, within(1e-9));
  }

  @Test
  void deviationIsPaidPerHour() {
    trip("t1", K_Z, "08:00", 60, 1, 20);
    bus("b1", "K");
    assign("t1", "b1", "08:30");

    assertThat(evaluate()).isCloseTo(120 + 0.2 * 30 + 300 + 50 * 0.5, within(1e-9));
  }

  @Test
  void earlierDepartureIsPaidLikeLaterOne() {
    trip("t1", K_Z, "08:00", 60, 1, 20);
    bus("b1", "K");
    assign("t1", "b1", "07:30");

    assertThat(evaluate()).isCloseTo(120 + 0.2 * 30 + 300 + 50 * 0.5, within(1e-9));
  }

  @Test
  void unassignedTripCostsMoreForHigherPriority() {
    trip("t1", K_Z, "08:00", 0, 0, 20);
    bus("b1", "K");
    assertThat(evaluate()).isEqualTo(10_000);

    demands.clear();
    trip("t1", K_Z, "08:00", 0, 3, 20);
    assertThat(evaluate()).isEqualTo(40_000);
  }

  @Test
  void conflictIsPenalised() {
    // другий рейс іде, поки перший ще триває, тож це конфлікт OVERLAP
    trip("t1", K_Z, "08:00", 0, 1, 20);
    trip("t2", K_Z, "09:00", 0, 1, 20);
    bus("b1", "K");
    assign("t1", "b1", "08:00");
    assign("t2", "b1", "09:00");

    assertThat(evaluate()).isGreaterThanOrEqualTo(WeightedCostFunction.PER_CONFLICT);
  }

  @Test
  void leavingATripUnassignedIsCheaperThanAConflict() {
    trip("t1", K_Z, "08:00", 0, 1, 20);
    trip("t2", K_Z, "09:00", 0, 0, 20);
    bus("b1", "K");
    assign("t1", "b1", "08:00");
    double honest = evaluate();

    assign("t2", "b1", "09:00");
    assertThat(evaluate()).isGreaterThan(honest);
  }
}
