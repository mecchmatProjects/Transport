package transport.reporting;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import transport.model.City;
import transport.model.Contact;
import transport.model.Luggage;
import transport.model.LuggageStatus;
import transport.model.Passenger;
import transport.model.PassengerLuggage;
import transport.model.Route;
import transport.model.RouteSegment;
import transport.model.Shipment;
import transport.model.Ticket;
import transport.model.TicketStatus;
import transport.model.Trip;
import transport.repository.InMemoryRepository;
import transport.repository.Repository;

/** Два маршрути, рейси на 23 і 24 вересня; квитки й багаж додаються напряму в репозиторії. */
final class ReportFixture {

  static final City KYIV = new City("KYIV", "Kyiv", 50.4501, 30.5234);
  static final City RIVNE = new City("RIVNE", "Rivne", 50.6199, 26.2516);
  static final City LUTSK = new City("LUTSK", "Lutsk", 50.7472, 25.3254);
  static final City UMAN = new City("UMAN", "Uman", 48.7484, 30.2219);
  static final LocalDate DAY_1 = LocalDate.of(2026, 9, 23);
  static final LocalDate DAY_2 = LocalDate.of(2026, 9, 24);
  private static final LocalDateTime SOLD_AT = LocalDateTime.of(2026, 9, 1, 12, 0);
  private static final Contact CONTACT = new Contact("Olena Shevchuk", null);

  static final Route LUTSK_ROUTE = Route.withUniformDwell(12, "Kyiv - Lutsk", List.of(
      new RouteSegment(KYIV, RIVNE, 330, Duration.ofMinutes(270)),
      new RouteSegment(RIVNE, LUTSK, 75, Duration.ofMinutes(70))), Duration.ofMinutes(10));
  static final Route UMAN_ROUTE = Route.withUniformDwell(7, "Kyiv - Uman", List.of(
      new RouteSegment(KYIV, UMAN, 210, Duration.ofMinutes(180))), Duration.ZERO);

  final Repository<Trip, String> trips = new InMemoryRepository<>("Trip", Trip::getId);
  final Repository<Ticket, String> tickets = new InMemoryRepository<>("Ticket", Ticket::getNumber);
  final Repository<Luggage, String> luggage = new InMemoryRepository<>("Luggage", Luggage::getId);

  ReportFixture() {
    trips.add(new Trip("L1", LUTSK_ROUTE, DAY_1, LocalTime.of(8, 0)));
    trips.add(new Trip("L2", LUTSK_ROUTE, DAY_2, LocalTime.of(8, 0)));
    trips.add(new Trip("U1", UMAN_ROUTE, DAY_1, LocalTime.of(9, 0)));
  }

  Ticket ticket(String number, String tripId, String passengerId, String price,
      TicketStatus status) {
    Ticket ticket = new Ticket(number, tripId, new Passenger(passengerId, "P " + passengerId, null),
        "KYIV", tripId.startsWith("U") ? "UMAN" : "LUTSK", 1, new BigDecimal(price), SOLD_AT,
        status);
    tickets.add(ticket);
    return ticket;
  }

  Luggage passengerLuggage(String id, Ticket ticket, double kg, String price,
      LuggageStatus status) {
    Luggage item = new PassengerLuggage(id, ticket.getTripId(), ticket.getFromCityId(),
        ticket.getToCityId(), kg, 0.1, new BigDecimal(price), status, ticket.getNumber());
    luggage.add(item);
    return item;
  }

  Luggage shipment(String id, String tripId, double kg, String price, LuggageStatus status) {
    Luggage item = new Shipment(id, tripId, "KYIV", tripId.startsWith("U") ? "UMAN" : "LUTSK",
        kg, 0.1, new BigDecimal(price), status, CONTACT, CONTACT);
    luggage.add(item);
    return item;
  }
}
