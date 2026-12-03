package transport.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;
import transport.config.AppConfig;
import transport.model.Bus;
import transport.model.BusStatus;
import transport.model.City;
import transport.model.Contact;
import transport.model.Luggage;
import transport.model.Passenger;
import transport.model.Route;
import transport.model.Tariff;
import transport.model.Ticket;
import transport.model.Trip;
import transport.repository.InMemoryRepository;
import transport.repository.Repository;
import transport.repository.TariffKey;
import transport.repository.json.JsonStorage;
import transport.reporting.BusReport;
import transport.reporting.LuggageReport;
import transport.reporting.ReportPeriod;
import transport.reporting.SalesReport;
import transport.service.LuggageService;
import transport.service.TariffService;
import transport.service.TicketService;
import transport.service.TripService;
import transport.service.tariff.FallbackTariffPolicy;

/**
 * Звіти продажів, багажу й автобусів; якщо в даних продажів немає, спершу продає демо-рейси в
 * пам'яті.
 */
final class ReportsDemo {

  static final LocalDate DAY_1 = LocalDate.of(2026, 12, 1);
  static final LocalDate DAY_2 = LocalDate.of(2026, 12, 2);
  // Демо продають на рейси 01.12 і 02.12, тому «зараз» зафіксовано до них
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-25T10:00:00Z"), ZoneOffset.UTC);
  private static final Contact SENDER = new Contact("Olena Shevchuk", null);
  private static final Contact RECIPIENT = new Contact("Taras Bondar", "+380671234567");

  private final Path dataDir;
  private final PrintStream out;
  private final ReportPeriod period;

  ReportsDemo(Path dataDir, PrintStream out, ReportPeriod period) {
    this.dataDir = dataDir;
    this.out = out;
    this.period = period;
  }

  void run() {
    JsonStorage storage = JsonStorage.openSkippingInvalid(dataDir);
    Repository<Trip, String> trips = storage.trips();
    Repository<Ticket, String> tickets = storage.tickets();
    Repository<Luggage, String> luggage = storage.luggage();
    if (tickets.count() == 0 && luggage.count() == 0) {
      out.println("No sales in " + dataDir + ", selling demo trips in memory (data unchanged)");
      trips = new InMemoryRepository<>("Trip", Trip::getId);
      tickets = new InMemoryRepository<>("Ticket", Ticket::getNumber);
      luggage = new InMemoryRepository<>("Luggage", Luggage::getId);
      sellDemo(storage, trips, tickets, luggage);
    }
    out.println();
    out.print(new SalesReport(tickets, trips, period).render());
    out.println();
    out.print(new LuggageReport(luggage, trips, period).render());
    out.println();
    out.print(new BusReport(storage.buses(), trips, tickets, period).render());
  }

  private void sellDemo(JsonStorage storage, Repository<Trip, String> trips,
      Repository<Ticket, String> ticketRepo, Repository<Luggage, String> luggageRepo) {
    Repository<City, String> cities = copy("City", City::id, storage.cities());
    Repository<Route, Integer> routes = copy("Route", Route::number, storage.routes());
    Repository<Tariff, TariffKey> tariffs = copy("Tariff", TariffKey::of, storage.tariffs());
    Repository<Bus, String> buses = copy("Bus", Bus::getId, storage.buses());
    TripService tripService = new TripService(trips, routes, buses, ticketRepo, luggageRepo);
    var pricing = FallbackTariffPolicy.tableThenDistance(
        new TariffService(tariffs, cities, routes), AppConfig.load(dataDir).tariff());
    LuggageService luggage =
        new LuggageService(luggageRepo, ticketRepo, trips, buses, pricing, CLOCK);
    TicketService tickets = new TicketService(ticketRepo, trips, buses, pricing, luggage, CLOCK);

    List<Bus> free = buses.findAll(b -> b.getStatus() == BusStatus.AVAILABLE);
    Trip first = trip(tripService, routes.getById(1), DAY_1, free.get(0));
    Trip second = trip(tripService, routes.getById(2), DAY_1, free.get(1));
    Trip third = trip(tripService, routes.getById(3), DAY_2, free.get(2));

    List<Ticket> sold = List.of(
        sellWhole(tickets, first, "P1", "Ivan Petrenko"),
        sellFirstLeg(tickets, first, "P2", "Oksana Melnyk"),
        sellWhole(tickets, first, "P3", "Andrii Koval"),
        sellWhole(tickets, first, "P4", "Iryna Tkachenko"),
        sellWhole(tickets, second, "P1", "Ivan Petrenko"),
        sellWhole(tickets, second, "P5", "Mykola Hnatiuk"),
        sellWhole(tickets, third, "P6", "Sofiia Lysenko"));
    luggage.registerPassengerLuggage(sold.get(0).getNumber(), 18, 0.1);
    luggage.registerPassengerLuggage(sold.get(5).getNumber(), 23, 0.15);
    tickets.cancel(sold.get(3).getNumber());
    tickets.markUsed(sold.get(0).getNumber());
    Luggage delivered = shipment(luggage, first, 12);
    Luggage onTheWay = shipment(luggage, second, 7.5);
    Luggage cancelled = shipment(luggage, third, 30);
    for (String id : List.of(delivered.getId(), onTheWay.getId())) {
      luggage.load(id);
      luggage.depart(id);
    }
    luggage.arrive(delivered.getId());
    luggage.deliver(delivered.getId());
    luggage.cancel(cancelled.getId());
    tripService.start(first.getId());
    tripService.complete(first.getId());
  }

  private static Trip trip(TripService service, Route route, LocalDate date, Bus bus) {
    String id = "DEMO-R" + route.number() + "-" + date;
    service.create(new Trip(id, route, date, LocalTime.of(8, 0)));
    return service.assignBus(id, bus.getId());
  }

  private static Ticket sellWhole(TicketService tickets, Trip trip, String id, String name) {
    Route route = trip.getRoute();
    return tickets.sell(trip.getId(), new Passenger(id, name, null), route.origin().id(),
        route.destination().id());
  }

  private static Ticket sellFirstLeg(TicketService tickets, Trip trip, String id, String name) {
    List<City> stops = trip.getRoute().stops();
    return tickets.sell(trip.getId(), new Passenger(id, name, null), stops.get(0).id(),
        stops.get(1).id());
  }

  private static Luggage shipment(LuggageService luggage, Trip trip, double kg) {
    Route route = trip.getRoute();
    return luggage.registerShipment(trip.getId(), route.origin().id(), route.destination().id(),
        kg, 0.1, SENDER, RECIPIENT);
  }

  private static <T, ID> Repository<T, ID> copy(
      String name, Function<T, ID> id, Repository<T, ID> source) {
    Repository<T, ID> target = new InMemoryRepository<>(name, id);
    source.findAll().forEach(target::add);
    return target;
  }
}
