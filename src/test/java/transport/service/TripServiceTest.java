package transport.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static transport.service.ServiceFixture.DATE;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import transport.exception.InvalidStatusTransitionException;
import transport.exception.ScheduleConflictException;
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.BusStatus;
import transport.model.Contact;
import transport.model.Luggage;
import transport.model.LuggageStatus;
import transport.model.Passenger;
import transport.model.Route;
import transport.model.Shipment;
import transport.model.Ticket;
import transport.model.TicketStatus;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.reporting.LuggageReport;
import transport.reporting.ReportPeriod;
import transport.reporting.SalesReport;

class TripServiceTest {

  private final ServiceFixture f = new ServiceFixture();
  private final TripService service = f.tripService;

  @Test
  void rejectsUnknownOrOutdatedRoute() {
    Trip unknown = new Trip("T9", ServiceFixture.kyivLutsk(99), DATE, LocalTime.of(8, 0));
    assertThatThrownBy(() -> service.create(unknown)).hasMessageContaining("unknown route");

    Route outdated = new Route(12, "Old name", f.route12.segments());
    Trip stale = new Trip("T8", outdated, DATE, LocalTime.of(8, 0));
    assertThatThrownBy(() -> service.create(stale))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("differs");
  }

  // Рейс 08:00–14:00; 13:00 перекривається, 14:00 вже ні (розворот перевіряє ConflictChecker)
  @Test
  void assignBusRejectsOverlap() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.create(f.trip("T2", LocalTime.of(13, 0)));
    service.create(f.trip("T3", LocalTime.of(14, 0)));
    service.assignBus("T1", "AA1234");

    assertThatThrownBy(() -> service.assignBus("T2", "AA1234"))
        .isInstanceOf(ScheduleConflictException.class)
        .hasMessageContaining("T1");
    assertThat(service.assignBus("T3", "AA1234").getBusId()).isEqualTo("AA1234");
  }

  @Test
  void createChecksPreassignedBus() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.assignBus("T1", "AA1234");
    Trip overlapping = f.trip("T2", LocalTime.of(9, 0));
    overlapping.assignBus("AA1234");

    assertThatThrownBy(() -> service.create(overlapping))
        .isInstanceOf(ScheduleConflictException.class);
  }

  @Test
  void assignBusRejectsBusInMaintenance() {
    f.buses.add(new Bus("CC0001", "MAN", 50, 1200, "KYIV", BusStatus.MAINTENANCE, List.of()));
    service.create(f.trip("T1", LocalTime.of(8, 0)));

    assertThatThrownBy(() -> service.assignBus("T1", "CC0001"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("MAINTENANCE");
  }

  @Test
  void cancelledTripFreesBus() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.create(f.trip("T2", LocalTime.of(9, 0)));
    service.assignBus("T1", "AA1234");
    service.cancel("T1");

    assertThat(service.assignBus("T2", "AA1234").getBusId()).isEqualTo("AA1234");
    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.CANCELLED);
  }

  @Test
  void cancelTwiceIsInvalidTransition() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.cancel("T1");

    assertThatThrownBy(() -> service.cancel("T1"))
        .isInstanceOf(InvalidStatusTransitionException.class);
    assertThatThrownBy(() -> service.assignBus("T1", "AA1234"))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void startWithoutBusIsRejected() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));

    assertThatThrownBy(() -> service.start("T1"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("no bus");
    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.SCHEDULED);
  }

  @Test
  void startThenCompleteIsStoredAndKeepsTheBus() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.assignBus("T1", "AA1234");

    assertThat(service.start("T1").getStatus()).isEqualTo(TripStatus.IN_PROGRESS);
    assertThat(f.trips.getById("T1").getStatus()).isEqualTo(TripStatus.IN_PROGRESS);
    assertThat(service.complete("T1").getStatus()).isEqualTo(TripStatus.COMPLETED);
    assertThat(f.trips.getById("T1").getStatus()).isEqualTo(TripStatus.COMPLETED);
    assertThat(service.get("T1").getBusId()).isEqualTo("AA1234");
  }

  @Test
  void wrongLifecycleStepsAreInvalidTransitions() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.assignBus("T1", "AA1234");

    assertThatThrownBy(() -> service.complete("T1"))
        .isInstanceOf(InvalidStatusTransitionException.class);
    service.start("T1");
    assertThatThrownBy(() -> service.start("T1"))
        .isInstanceOf(InvalidStatusTransitionException.class);
    assertThatThrownBy(() -> service.cancel("T1"))
        .isInstanceOf(InvalidStatusTransitionException.class);
    service.complete("T1");
    assertThatThrownBy(() -> service.complete("T1"))
        .isInstanceOf(InvalidStatusTransitionException.class);
    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.COMPLETED);
  }

  @Test
  void cancelCancelsSoldTicketsAndLuggageOfTheTrip() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.create(f.trip("T2", LocalTime.of(13, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    sellOn("TK2", "T1", "RIVNE", "LUTSK", 1);
    sellOn("TK3", "T1", "KYIV", "LUTSK", 2);
    f.tickets.getById("TK3").cancel();
    sellOn("TK9", "T2", "KYIV", "LUTSK", 1);
    shipmentOn("S1", "T1", "KYIV", "RIVNE", 10);
    shipmentOn("S2", "T1", "KYIV", "LUTSK", 20);
    f.luggage.getById("S2").load();
    shipmentOn("S9", "T2", "KYIV", "LUTSK", 30);

    service.cancel("T1");

    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.CANCELLED);
    assertThat(f.tickets.findAll(t -> t.getTripId().equals("T1")))
        .extracting(Ticket::getStatus).containsOnly(TicketStatus.CANCELLED);
    assertThat(f.luggage.findAll(l -> l.getTripId().equals("T1")))
        .extracting(Luggage::getStatus).containsOnly(LuggageStatus.CANCELLED);
    assertThat(f.tickets.getById("TK9").getStatus()).isEqualTo(TicketStatus.SOLD);
    assertThat(f.luggage.getById("S9").getStatus()).isEqualTo(LuggageStatus.REGISTERED);
    ReportPeriod day = ReportPeriod.day(DATE);
    SalesReport.RouteSales sales = new SalesReport(f.tickets, f.trips, day).total();
    assertThat(sales.tickets()).isEqualTo(1);
    assertThat(sales.revenue()).isEqualByComparingTo("100");
    assertThat(new LuggageReport(f.luggage, f.trips, day).total().weightKg()).isEqualTo(30);
  }

  @Test
  void tripWithUsedTicketIsNotCancelled() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    sellOn("TK2", "T1", "KYIV", "LUTSK", 2);
    f.tickets.getById("TK1").markUsed();
    shipmentOn("S1", "T1", "KYIV", "RIVNE", 10);

    assertThatThrownBy(() -> service.cancel("T1"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("TK1");

    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.SCHEDULED);
    assertThat(f.tickets.getById("TK2").getStatus()).isEqualTo(TicketStatus.SOLD);
    assertThat(f.luggage.getById("S1").getStatus()).isEqualTo(LuggageStatus.REGISTERED);
  }

  @Test
  void tripWithLuggageInTransitIsNotCancelled() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    shipmentOn("S1", "T1", "KYIV", "RIVNE", 10);
    shipmentOn("S2", "T1", "KYIV", "LUTSK", 10);
    f.luggage.getById("S2").load();
    f.luggage.getById("S2").depart();

    assertThatThrownBy(() -> service.cancel("T1"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("S2")
        .hasMessageContaining("IN_TRANSIT");

    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.SCHEDULED);
    assertThat(f.tickets.getById("TK1").getStatus()).isEqualTo(TicketStatus.SOLD);
    assertThat(f.luggage.getById("S1").getStatus()).isEqualTo(LuggageStatus.REGISTERED);
  }

  @Test
  void cannotDeleteTripWithAnyTicket() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    f.tickets.add(f.ticket("TK1", "T1"));
    f.tickets.getById("TK1").markUsed();

    assertThatThrownBy(() -> service.delete("T1")).hasMessageContaining("tickets");

    f.tickets.deleteById("TK1");
    service.delete("T1");
    assertThat(service.list()).isEmpty();
  }

  @Test
  void updateCannotChangeStatusRouteOrBus() {
    f.routes.add(ServiceFixture.kyivLutsk(13));
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.cancel("T1");

    Trip revived = new Trip("T1", f.route12, DATE, LocalTime.of(8, 0), null, TripStatus.SCHEDULED);
    assertThatThrownBy(() -> service.update(revived)).hasMessageContaining("status");

    service.create(f.trip("T2", LocalTime.of(8, 0)));
    Trip completed =
        new Trip("T2", f.route12, DATE, LocalTime.of(8, 0), null, TripStatus.COMPLETED);
    assertThatThrownBy(() -> service.update(completed)).hasMessageContaining("status");

    Trip otherRoute = new Trip("T2", f.routes.getById(13), DATE, LocalTime.of(8, 0));
    assertThatThrownBy(() -> service.update(otherRoute)).hasMessageContaining("route");

    Trip withBus = f.trip("T2", LocalTime.of(8, 0));
    withBus.assignBus("AA1234");
    assertThatThrownBy(() -> service.update(withBus)).hasMessageContaining("assignBus");

    assertThat(service.get("T1").getStatus()).isEqualTo(TripStatus.CANCELLED);
    assertThat(service.get("T2").getStatus()).isEqualTo(TripStatus.SCHEDULED);
  }

  // Мутація отриманого рейсу не потрапляє в репозиторій, навіть якщо update впав
  @Test
  void failedUpdateLeavesStoredTripUnchanged() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.create(f.trip("T2", LocalTime.of(9, 0)));
    service.assignBus("T1", "AA1234");

    Trip t2 = service.get("T2");
    t2.assignBus("AA1234");
    assertThatThrownBy(() -> service.update(t2)).isInstanceOf(ValidationException.class);

    assertThat(service.get("T2").getBusId()).isNull();
  }

  @Test
  void updateReschedulesAndRechecksBus() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.create(f.trip("T2", LocalTime.of(15, 0)));
    service.assignBus("T1", "AA1234");
    service.assignBus("T2", "AA1234");

    Trip earlier = service.get("T2");
    earlier.reschedule(LocalTime.of(12, 0));
    assertThatThrownBy(() -> service.update(earlier))
        .isInstanceOf(ScheduleConflictException.class);
    assertThat(service.get("T2").getDepartureTime()).isEqualTo(LocalTime.of(15, 0));

    Trip later = service.get("T2");
    later.reschedule(LocalTime.of(16, 0));
    service.update(later);
    assertThat(service.get("T2").getDepartureTime()).isEqualTo(LocalTime.of(16, 0));
  }

  @Test
  void queriesAreSortedByDeparture() {
    service.create(f.trip("T2", LocalTime.of(15, 0)));
    service.create(f.trip("T1", LocalTime.of(7, 0)));
    service.create(new Trip("T3", f.route12, DATE.plusDays(1), LocalTime.of(6, 0)));
    service.assignBus("T2", "AA1234");

    assertThat(service.findByDate(DATE)).extracting(Trip::getId).containsExactly("T1", "T2");
    assertThat(service.findByRoute(12)).extracting(Trip::getId)
        .containsExactly("T1", "T2", "T3");
    assertThat(service.findByBus("AA1234")).extracting(Trip::getId).containsExactly("T2");
    assertThat(service.findByBus("NOBUS")).isEmpty();
  }

  // Рев'ю PR #10, N1: об'єкт, повернутий командою, не є збереженим екземпляром
  @Test
  void returnedTripIsDetachedFromRepository() {
    service.create(f.trip("T1", LocalTime.of(6, 0)));
    service.create(f.trip("T2", LocalTime.of(18, 0)));
    service.assignBus("T1", "AA1234");

    Trip assigned = service.assignBus("T2", "AA1234");
    assigned.reschedule(LocalTime.of(9, 0));

    assertThat(service.get("T2").getDepartureTime()).isEqualTo(LocalTime.of(18, 0));
    service.update(service.get("T1"));
  }

  // N2: об'єкт, переданий у create, після виклику можна змінювати без наслідків
  @Test
  void createStoresCopyOfArgument() {
    service.create(f.trip("T1", LocalTime.of(6, 0)));
    service.assignBus("T1", "AA1234");
    Trip mine = f.trip("T2", LocalTime.of(18, 0));
    service.create(mine);

    mine.assignBus("AA1234");
    mine.reschedule(LocalTime.of(8, 30));

    Trip stored = service.get("T2");
    assertThat(stored.getBusId()).isNull();
    assertThat(stored.getDepartureTime()).isEqualTo(LocalTime.of(18, 0));
  }

  // N3: об'єкт, переданий у update, після виклику можна змінювати без наслідків
  @Test
  void updateStoresCopyOfArgument() {
    service.create(f.trip("T1", LocalTime.of(6, 0)));
    Trip upd = service.get("T1");
    upd.reschedule(LocalTime.of(7, 0));
    service.update(upd);

    upd.changeStatus(TripStatus.CANCELLED);

    Trip stored = service.get("T1");
    assertThat(stored.getStatus()).isEqualTo(TripStatus.SCHEDULED);
    assertThat(stored.getDepartureTime()).isEqualTo(LocalTime.of(7, 0));
  }

  // Рев'ю PR #21, п. 2: заміна автобуса не має обходити контроль місць
  @Test
  void assignBusRejectsBusWithTooFewSeats() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    service.assignBus("T1", "AA1234");
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    sellOn("TK2", "T1", "KYIV", "RIVNE", 2);
    service.unassignBus("T1");
    f.buses.add(new Bus("TINY", "Mini", 1, 100, "KYIV"));
    f.buses.add(new Bus("PAIR", "Mini", 2, 100, "KYIV"));

    assertThatThrownBy(() -> service.assignBus("T1", "TINY"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("seats");
    assertThat(service.get("T1").hasBus()).isFalse();
    assertThat(service.assignBus("T1", "PAIR").getBusId()).isEqualTo("PAIR");
  }

  @Test
  void assignBusRejectsBusTooSmallForLuggage() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    shipmentOn("S1", "T1", "KYIV", "LUTSK", 90);
    f.buses.add(new Bus("LIGHT", "Mini", 10, 89.9, "KYIV"));
    f.buses.add(new Bus("EXACT", "Mini", 10, 90, "KYIV"));

    assertThatThrownBy(() -> service.assignBus("T1", "LIGHT"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("luggage");
    assertThat(service.get("T1").hasBus()).isFalse();
    assertThat(service.assignBus("T1", "EXACT").getBusId()).isEqualTo("EXACT");
  }

  @Test
  void assignBusRejectsTicketForSeatBeyondBus() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 5);
    f.buses.add(new Bus("SMALL", "Mini", 4, 100, "KYIV"));

    assertThatThrownBy(() -> service.assignBus("T1", "SMALL"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("seat 5");
  }

  // Пасажири на різних ділянках не складаються, скасовані квиток і багаж не враховуються
  @Test
  void assignBusCountsPeakPerSegmentAndIgnoresCancelled() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "ZHYTOMYR", 1);
    sellOn("TK2", "T1", "RIVNE", "LUTSK", 1);
    sellOn("TK3", "T1", "KYIV", "LUTSK", 1);
    shipmentOn("S1", "T1", "KYIV", "ZHYTOMYR", 50);
    shipmentOn("S2", "T1", "RIVNE", "LUTSK", 50);
    shipmentOn("S3", "T1", "KYIV", "LUTSK", 500);
    f.buses.add(new Bus("ONE", "Mini", 1, 100, "KYIV"));

    assertThatThrownBy(() -> service.assignBus("T1", "ONE"))
        .isInstanceOf(ValidationException.class);

    f.tickets.getById("TK3").cancel();
    f.luggage.getById("S3").cancel();

    assertThat(service.assignBus("T1", "ONE").getBusId()).isEqualTo("ONE");
  }

  @Test
  void assignBusCountsUsedTickets() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    sellOn("TK2", "T1", "ZHYTOMYR", "LUTSK", 1);
    f.tickets.getById("TK1").markUsed();
    f.buses.add(new Bus("TINY", "Mini", 1, 100, "KYIV"));

    assertThatThrownBy(() -> service.assignBus("T1", "TINY"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("2 passengers");
  }

  @Test
  void soldLoadIsThePeakSegmentAndTheHighestSeat() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));
    sellOn("TK1", "T1", "KYIV", "RIVNE", 1);
    sellOn("TK2", "T1", "ZHYTOMYR", "LUTSK", 7);
    sellOn("TK3", "T1", "KYIV", "LUTSK", 3);
    f.tickets.getById("TK3").cancel();
    shipmentOn("S1", "T1", "KYIV", "RIVNE", 10);
    shipmentOn("S2", "T1", "RIVNE", "LUTSK", 5);

    TripLoad.Sold sold = service.soldLoad("T1");

    assertThat(sold.passengers()).isEqualTo(2);
    assertThat(sold.maxSeat()).isEqualTo(7);
    assertThat(sold.seatsNeeded()).isEqualTo(7);
    assertThat(sold.luggageKg()).isEqualTo(10);
  }

  @Test
  void soldLoadOfEmptyTripIsZero() {
    service.create(f.trip("T1", LocalTime.of(8, 0)));

    assertThat(service.soldLoad("T1")).isEqualTo(new TripLoad.Sold(0, 0, 0));
  }

  private void sellOn(String number, String tripId, String from, String to, int seat) {
    f.tickets.add(new Ticket(number, tripId, new Passenger("P1", "Ivan Petrenko", null), from, to,
        seat, new BigDecimal("100"), LocalDateTime.of(2026, 9, 1, 12, 0)));
  }

  private void shipmentOn(String id, String tripId, String from, String to, double kg) {
    f.luggage.add(new Shipment(id, tripId, from, to, kg, 0.1, BigDecimal.TEN,
        new Contact("Olena", null), new Contact("Taras", "+380671234567")));
  }

  @Test
  void listReturnsCopies() {
    service.create(f.trip("T1", LocalTime.of(6, 0)));

    service.list().get(0).changeStatus(TripStatus.CANCELLED);
    service.findByDate(DATE).get(0).assignBus("AA1234");

    Trip stored = service.get("T1");
    assertThat(stored.getStatus()).isEqualTo(TripStatus.SCHEDULED);
    assertThat(stored.hasBus()).isFalse();
  }
}
