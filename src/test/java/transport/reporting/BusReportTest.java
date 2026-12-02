package transport.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static transport.reporting.ReportFixture.DAY_1;
import static transport.reporting.ReportFixture.DAY_2;
import static transport.reporting.ReportFixture.LUTSK_ROUTE;
import static transport.reporting.ReportFixture.UMAN_ROUTE;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import transport.model.Bus;
import transport.model.Passenger;
import transport.model.Route;
import transport.model.Ticket;
import transport.model.TicketStatus;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.reporting.BusReport.BusStats;
import transport.repository.InMemoryRepository;
import transport.repository.Repository;

class BusReportTest {

  private final ReportFixture f = new ReportFixture();
  private final Repository<Bus, String> buses = new InMemoryRepository<>("Bus", Bus::getId);

  private BusReport report(ReportPeriod period) {
    return new BusReport(buses, f.trips, f.tickets, period);
  }

  private void bus(String id, int seats) {
    buses.add(new Bus(id, "Setra", seats, 1500, "KYIV"));
  }

  private void trip(String id, Route route, java.time.LocalDate date, String busId,
      TripStatus status) {
    f.trips.add(new Trip(id, route, date, LocalTime.of(10, 0), busId, status));
  }

  private void ticket(String number, String tripId, String from, String to, TicketStatus status) {
    f.tickets.add(
        new Ticket(
            number, tripId, new Passenger("P" + number, "P " + number, null), from, to, 1,
            new BigDecimal("100"), LocalDateTime.of(2026, 9, 1, 12, 0), status));
  }

  private BusStats stats(BusReport report, String busId) {
    return report.byBus().stream().filter(s -> s.busId().equals(busId)).findFirst().orElseThrow();
  }

  @Test
  void tripsDistanceHoursAndLoadPerBus() {
    bus("B1", 50);
    trip("X1", LUTSK_ROUTE, DAY_1, "B1", TripStatus.COMPLETED);
    trip("X2", UMAN_ROUTE, DAY_2, "B1", TripStatus.SCHEDULED);
    ticket("T1", "X1", "KYIV", "LUTSK", TicketStatus.SOLD);
    ticket("T2", "X1", "KYIV", "LUTSK", TicketStatus.USED);

    BusStats b1 = stats(report(ReportPeriod.all()), "B1");

    assertThat(b1.trips()).isEqualTo(2);
    assertThat(b1.completed()).isEqualTo(1);
    assertThat(b1.distanceKm()).isEqualTo(405 + 210);
    assertThat(b1.workTime())
        .isEqualTo(LUTSK_ROUTE.totalDuration().plus(UMAN_ROUTE.totalDuration()));
    // 2 пасажири на весь маршрут Луцька з 50 місць, Умань порожня
    assertThat(b1.loadPercent()).isCloseTo(100.0 * 2 * 405 / (50 * (405 + 210)), within(1e-9));
  }

  @Test
  void ticketOnPartOfRouteCountsOnlyItsLeg() {
    bus("B1", 10);
    trip("X1", LUTSK_ROUTE, DAY_1, "B1", TripStatus.SCHEDULED);
    ticket("T1", "X1", "KYIV", "RIVNE", TicketStatus.SOLD);

    assertThat(stats(report(ReportPeriod.all()), "B1").loadPercent())
        .isCloseTo(100.0 * 330 / (10 * 405), within(1e-9));
  }

  @Test
  void cancelledTripsCancelledTicketsAndTripsWithoutBusAreSkipped() {
    bus("B1", 50);
    trip("X1", LUTSK_ROUTE, DAY_1, "B1", TripStatus.CANCELLED);
    trip("X2", UMAN_ROUTE, DAY_1, "B1", TripStatus.SCHEDULED);
    trip("X3", UMAN_ROUTE, DAY_2, null, TripStatus.SCHEDULED);
    ticket("T1", "X2", "KYIV", "UMAN", TicketStatus.CANCELLED);
    ticket("T2", "X1", "KYIV", "LUTSK", TicketStatus.SOLD);

    BusReport report = report(ReportPeriod.all());

    assertThat(stats(report, "B1").trips()).isEqualTo(1);
    assertThat(stats(report, "B1").distanceKm()).isEqualTo(210);
    assertThat(stats(report, "B1").loadPercent()).isZero();
    assertThat(report.total().trips()).isEqualTo(1);
  }

  @Test
  void periodFiltersByTripDate() {
    bus("B1", 50);
    trip("X1", LUTSK_ROUTE, DAY_1, "B1", TripStatus.SCHEDULED);
    trip("X2", LUTSK_ROUTE, DAY_2, "B1", TripStatus.SCHEDULED);

    BusReport day2 = report(ReportPeriod.day(DAY_2));

    assertThat(stats(day2, "B1").trips()).isEqualTo(1);
    assertThat(day2.title()).isEqualTo("Buses, 2026-09-24");
  }

  @Test
  void busesAreSortedByTripsAndIdleBusIsListed() {
    bus("B1", 50);
    bus("B2", 50);
    bus("B3", 50);
    trip("X1", UMAN_ROUTE, DAY_1, "B2", TripStatus.SCHEDULED);
    trip("X2", UMAN_ROUTE, DAY_2, "B2", TripStatus.SCHEDULED);
    trip("X3", LUTSK_ROUTE, DAY_1, "B3", TripStatus.SCHEDULED);

    BusReport report = report(ReportPeriod.all());

    assertThat(report.byBus()).extracting(BusStats::busId).containsExactly("B2", "B3", "B1");
    assertThat(stats(report, "B1").trips()).isZero();
  }

  @Test
  void tripOfDeletedBusIsNotCounted() {
    bus("B1", 50);
    trip("X1", UMAN_ROUTE, DAY_1, "GONE", TripStatus.SCHEDULED);

    assertThat(report(ReportPeriod.all()).total().trips()).isZero();
  }

  @Test
  void totalLoadIsWeightedByDistanceAndSeats() {
    bus("B1", 10);
    bus("B2", 40);
    trip("X1", UMAN_ROUTE, DAY_1, "B1", TripStatus.SCHEDULED);
    trip("X2", UMAN_ROUTE, DAY_2, "B2", TripStatus.SCHEDULED);
    for (int i = 0; i < 5; i++) {
      ticket("T" + i, "X1", "KYIV", "UMAN", TicketStatus.SOLD);
    }

    // 5 пасажирів із 50 місць на двох однакових рейсах
    assertThat(report(ReportPeriod.all()).total().loadPercent())
        .isCloseTo(100.0 * 5 * 210 / (50 * 210), within(1e-9));
  }

  @Test
  void noBusesGiveOnlyZeroTotal() {
    BusReport report = report(ReportPeriod.all());

    assertThat(report.byBus()).isEmpty();
    assertThat(report.rows()).containsExactly(List.of("Total", "0", "0", "0.0", "0.0", "0.0"));
  }

  @Test
  void renderEndsWithTotal() {
    bus("B1", 50);
    trip("X1", UMAN_ROUTE, DAY_1, "B1", TripStatus.COMPLETED);

    String[] lines = report(ReportPeriod.all()).render().split("\n");

    assertThat(lines[0]).isEqualTo("== Buses, all dates ==");
    assertThat(lines[1]).startsWith("Bus ").endsWith("Work, h");
    assertThat(lines[lines.length - 1]).startsWith("Total").contains("210.0");
  }
}
