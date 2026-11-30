package transport.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static transport.service.ServiceFixture.DATE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.BusStatus;
import transport.model.ScheduleTemplate;
import transport.model.Ticket;
import transport.model.TimeWindow;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.optimization.Assignment;
import transport.optimization.GreedyOptimizer;
import transport.optimization.OptimizationResult;
import transport.optimization.ProblemInstance;
import transport.optimization.Schedule;
import transport.optimization.ScheduleMetrics;
import transport.optimization.ScheduleOptimizer;
import transport.optimization.TripDemand;
import transport.repository.json.JsonStorage;

class ScheduleServiceTest {

  private static final Duration FLEX = Duration.ofMinutes(30);

  private final ServiceFixture f = new ServiceFixture();
  private final ScheduleService service =
      new ScheduleService(
          f.routes,
          f.buses,
          f.templates,
          f.tripService,
          new GreedyOptimizer((schedule, problem) -> 0),
          ScheduleService.DEFAULT_CONSTRAINTS);

  private static String tripId(int hour, int minute) {
    return "R12-20260923-" + String.format("%02d%02d", hour, minute);
  }

  private void template(String id, int... hours) {
    List<LocalTime> times = Arrays.stream(hours).mapToObj(h -> LocalTime.of(h, 0)).toList();
    f.templates.add(ScheduleTemplate.daily(id, 12, times, FLEX, 40));
  }

  private Trip trip(String id) {
    return f.tripService.get(id);
  }

  @Test
  void problemFollowsTemplatesAndDays() {
    // 23.09.2026 середа
    template("R12", 8, 9);
    f.templates.add(
        new ScheduleTemplate(
            "R12-SAT", 12, List.of(LocalTime.of(10, 0)), EnumSet.of(DayOfWeek.SATURDAY), FLEX, 3,
            40, 0));
    ProblemInstance problem = service.problemFor(DATE);

    assertThat(problem.demands()).extracting("id").containsExactly(tripId(8, 0), tripId(9, 0));
    assertThat(problem.demands().get(0).flex()).isEqualTo(FLEX);
    assertThat(problem.demands().get(0).preferredDeparture()).isEqualTo(DATE.atTime(8, 0));
    assertThat(problem.buses()).hasSize(1);
  }

  @Test
  void scheduleCreatesTripsWithBuses() {
    f.buses.add(new Bus("AA5678", "Setra", 52, 1500, "KYIV"));
    template("R12", 8, 9);
    OptimizationResult result = service.schedule(DATE);

    assertThat(result.metrics().unassigned()).isZero();
    assertThat(f.tripService.findByDate(DATE)).hasSize(2).allMatch(Trip::hasBus);
    assertThat(trip(tripId(8, 0)).getBusId()).isNotEqualTo(trip(tripId(9, 0)).getBusId());
  }

  @Test
  void tripWithoutFreeBusStaysWithoutBus() {
    template("R12", 8, 9);
    OptimizationResult result = service.schedule(DATE);

    assertThat(result.metrics().unassigned()).isEqualTo(1);
    assertThat(f.tripService.findByDate(DATE)).hasSize(2);
    assertThat(f.tripService.findByDate(DATE).stream().filter(Trip::hasBus)).hasSize(1);
  }

  @Test
  void secondRunKeepsTheSameSchedule() {
    f.buses.add(new Bus("AA5678", "Setra", 52, 1500, "KYIV"));
    template("R12", 8, 9);
    service.schedule(DATE);
    List<Trip> first = f.tripService.findByDate(DATE);
    service.schedule(DATE);

    assertThat(f.tripService.findByDate(DATE))
        .extracting(Trip::getId, Trip::getBusId, Trip::getDepartureTime)
        .containsExactlyElementsOf(
            first.stream()
                .map(t -> tuple(t.getId(), t.getBusId(), t.getDepartureTime()))
                .toList());
  }

  @Test
  void existingTripMovesToPlannedTime() {
    template("R12", 8);
    f.tripService.create(new Trip(tripId(8, 0), f.route12, DATE, LocalTime.of(8, 20)));
    service.schedule(DATE);

    assertThat(trip(tripId(8, 0)).getDepartureTime()).isEqualTo(LocalTime.of(8, 0));
    assertThat(trip(tripId(8, 0)).hasBus()).isTrue();
  }

  @Test
  void cancelledTripIsLeftAlone() {
    template("R12", 8, 9);
    f.tripService.create(new Trip(tripId(8, 0), f.route12, DATE, LocalTime.of(8, 0)));
    f.tripService.cancel(tripId(8, 0));
    service.schedule(DATE);

    assertThat(trip(tripId(8, 0)).getStatus()).isEqualTo(TripStatus.CANCELLED);
    assertThat(trip(tripId(8, 0)).hasBus()).isFalse();
    assertThat(trip(tripId(9, 0)).hasBus()).isTrue();
  }

  @Test
  void busBusyWithTripOfPreviousDayIsNotUsed() {
    // рейс середи 22:00 триває до 04:20 четверга
    f.templates.add(
        new ScheduleTemplate(
            "A", 12, List.of(LocalTime.of(22, 0)), EnumSet.of(DayOfWeek.WEDNESDAY), FLEX, 1, 40,
            0));
    f.templates.add(
        new ScheduleTemplate(
            "B", 12, List.of(LocalTime.of(3, 0)), EnumSet.of(DayOfWeek.THURSDAY), FLEX, 1, 40,
            0));
    service.schedule(DATE);
    service.schedule(DATE.plusDays(1));

    assertThat(trip("A-20260923-2200").hasBus()).isTrue();
    assertThat(trip("B-20260924-0300").hasBus()).isFalse();

    f.buses.add(new Bus("AA5678", "Setra", 52, 1500, "KYIV"));
    service.schedule(DATE.plusDays(1));

    assertThat(trip("B-20260924-0300").getBusId()).isEqualTo("AA5678");
  }

  @Test
  void tripNearMidnightStaysOnItsDate() {
    // автобус недоступний 23:30-00:05, раніше flex дозволив би зсунути рейс на 00:05 наступної доби
    f.buses.save(
        new Bus(
            "AA1234", "Setra", 52, 1500, "KYIV", BusStatus.AVAILABLE,
            List.of(new TimeWindow(DATE.atTime(23, 30), DATE.plusDays(1).atTime(0, 5)))));
    f.templates.add(ScheduleTemplate.daily("N", 12, List.of(LocalTime.of(23, 50)), FLEX, 40));
    service.schedule(DATE);
    service.schedule(DATE);

    assertThat(f.tripService.findByDate(DATE)).extracting(Trip::getId)
        .containsExactly("N-20260923-2350");
    assertThat(f.tripService.findByDate(DATE.plusDays(1))).isEmpty();
  }

  @Test
  void busStillFarFromDepotIsNotUsedTheNextDay() {
    // рейс середи закінчується в Луцьку о 04:20, до Києва ще їхати майже 6 годин
    f.templates.add(
        new ScheduleTemplate(
            "A", 12, List.of(LocalTime.of(22, 0)), EnumSet.of(DayOfWeek.WEDNESDAY), FLEX, 1, 40,
            0));
    f.templates.add(
        new ScheduleTemplate(
            "B", 12, List.of(LocalTime.of(4, 25), LocalTime.of(12, 0)),
            EnumSet.of(DayOfWeek.THURSDAY), Duration.ZERO, 1, 40, 0));
    service.schedule(DATE);
    service.schedule(DATE.plusDays(1));

    assertThat(trip("B-20260924-0425").hasBus()).isFalse();
    assertThat(trip("B-20260924-1200").hasBus()).isTrue();
  }

  @Test
  void tripMovedToAnotherDayFailsBeforeAnyChange() {
    f.templates.add(
        ScheduleTemplate.daily("N", 12, List.of(LocalTime.of(23, 50)), FLEX, 40));
    f.tripService.create(new Trip("N-20260923-2350", f.route12, DATE, LocalTime.of(23, 50)));
    f.tripService.assignBus("N-20260923-2350", "AA1234");
    ScheduleService shifting =
        new ScheduleService(
            f.routes,
            f.buses,
            f.templates,
            f.tripService,
            new ScheduleOptimizer() {
              @Override
              public OptimizationResult optimize(ProblemInstance problem) {
                TripDemand demand = problem.demands().get(0);
                Schedule schedule = new Schedule(List.of(demand.id()));
                schedule.assign(
                    new Assignment(
                        demand.id(), "AA1234", demand.preferredDeparture().plusMinutes(30)));
                return new OptimizationResult(
                    schedule, 0, Duration.ZERO, ScheduleMetrics.of(schedule, problem));
              }

              @Override
              public String name() {
                return "shifting";
              }
            },
            ScheduleService.DEFAULT_CONSTRAINTS);

    assertThatThrownBy(() -> shifting.schedule(DATE)).isInstanceOf(ValidationException.class);
    assertThat(trip("N-20260923-2350").getBusId()).isEqualTo("AA1234");
  }

  @Test
  void soldTicketsKeepSmallBusAwayFromTrip() {
    f.templates.add(ScheduleTemplate.daily("R12", 12, List.of(LocalTime.of(8, 0)), FLEX, 15));
    service.schedule(DATE);
    for (int seat = 1; seat <= 30; seat++) {
      Ticket ticket = f.ticket("T" + seat, tripId(8, 0));
      f.tickets.add(
          new Ticket(
              ticket.getNumber(), ticket.getTripId(), ticket.getPassenger(), "KYIV", "RIVNE",
              seat, ticket.getPrice(), ticket.getSoldAt()));
    }
    Bus broken = f.buses.getById("AA1234");
    f.buses.save(
        new Bus(
            broken.getId(), broken.getModel(), broken.getSeats(), broken.getLuggageCapacityKg(),
            broken.getDepotCityId(), BusStatus.MAINTENANCE, List.of()));
    f.buses.add(new Bus("MINI", "Sprinter", 20, 300, "KYIV"));

    service.schedule(DATE);

    assertThat(trip(tripId(8, 0)).hasBus()).isFalse();
  }

  @Test
  void noBusesLeaveTripsWithoutBus() {
    f.buses.deleteById("AA1234");
    template("R12", 8);
    service.schedule(DATE);

    assertThat(f.tripService.findByDate(DATE)).hasSize(1).noneMatch(Trip::hasBus);
  }

  @Test
  void noTemplatesGiveNoTrips() {
    OptimizationResult result = service.schedule(DATE);

    assertThat(result.schedule().usedBusIds()).isEmpty();
    assertThat(f.tripService.findByDate(DATE)).isEmpty();
  }

  @Test
  void seedDataIsScheduledAndSaved(@TempDir Path dir) throws IOException {
    copySeedData(dir);
    LocalDate monday = LocalDate.of(2026, 11, 2);
    JsonStorage storage = JsonStorage.open(dir);
    TripService trips =
        new TripService(
            storage.trips(), storage.routes(), storage.buses(), storage.tickets(),
            storage.luggage());
    ScheduleService seed =
        new ScheduleService(
            storage.routes(),
            storage.buses(),
            storage.scheduleTemplates(),
            trips,
            new GreedyOptimizer((schedule, problem) -> 0),
            ScheduleService.DEFAULT_CONSTRAINTS);

    // шаблон R1-WE ходить лише у вихідні, тож у понеділок 14 рейсів
    OptimizationResult result = seed.schedule(monday);

    assertThat(result.metrics().conflicts()).isZero();
    assertThat(trips.findByDate(monday)).hasSize(14);
    assertThat(trips.findByDate(monday).stream().filter(Trip::hasBus))
        .hasSize(14 - result.metrics().unassigned());
    assertThat(JsonStorage.open(dir).trips().count()).isEqualTo(14);
  }

  private static void copySeedData(Path target) throws IOException {
    try (Stream<Path> files = Files.list(Path.of("data"))) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        Files.copy(file, target.resolve(file.getFileName()));
      }
    }
  }
}
