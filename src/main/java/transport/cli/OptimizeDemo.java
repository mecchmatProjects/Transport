package transport.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import transport.model.Bus;
import transport.model.Luggage;
import transport.model.Route;
import transport.model.ScheduleTemplate;
import transport.model.Ticket;
import transport.model.Trip;
import transport.optimization.CostFunction;
import transport.optimization.GreedyOptimizer;
import transport.optimization.LocalSearchOptimizer;
import transport.optimization.LowerBound;
import transport.optimization.OptimizationResult;
import transport.optimization.ProblemInstance;
import transport.optimization.ScheduleMetrics;
import transport.optimization.WeightedCostFunction;
import transport.repository.InMemoryRepository;
import transport.repository.Repository;
import transport.repository.json.JsonStorage;
import transport.reporting.TextTable;
import transport.service.ScheduleService;
import transport.service.TripService;

/** Розклад на дату: Greedy і Local Search, метрики, автобуси в рейсах; дані на диску не змінює. */
final class OptimizeDemo {

  static final int LOCAL_SEARCH_PASSES = 20;
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

  private final Path dataDir;
  private final PrintStream out;
  private final LocalDate date;

  OptimizeDemo(Path dataDir, PrintStream out, LocalDate date) {
    this.dataDir = dataDir;
    this.out = out;
    this.date = date;
  }

  OptimizationResult run() {
    JsonStorage storage = JsonStorage.openSkippingInvalid(dataDir);
    Repository<Route, Integer> routes = copy("Route", Route::number, storage.routes());
    Repository<Bus, String> buses = copy("Bus", Bus::getId, storage.buses());
    Repository<ScheduleTemplate, String> templates =
        copy("ScheduleTemplate", ScheduleTemplate::id, storage.scheduleTemplates());
    Repository<Trip, String> trips = copy("Trip", Trip::getId, storage.trips());
    Repository<Ticket, String> tickets = copy("Ticket", Ticket::getNumber, storage.tickets());
    Repository<Luggage, String> luggage = copy("Luggage", Luggage::getId, storage.luggage());
    TripService tripService = new TripService(trips, routes, buses, tickets, luggage);

    CostFunction cost = new WeightedCostFunction();
    GreedyOptimizer greedy = new GreedyOptimizer(cost);
    LocalSearchOptimizer localSearch =
        new LocalSearchOptimizer(greedy, cost, LOCAL_SEARCH_PASSES);
    ScheduleService service =
        new ScheduleService(
            routes, buses, templates, tripService, localSearch,
            ScheduleService.DEFAULT_CONSTRAINTS);

    ProblemInstance problem = service.problemFor(date);
    out.printf("Schedule for %s: %d trips, %d buses, lower bound %d bus(es)%n",
        date, problem.demands().size(), problem.buses().size(), LowerBound.minBuses(problem));
    OptimizationResult greedyResult = greedy.optimize(problem);
    // Local Search застосовується до рейсів через ScheduleService, Greedy лише для порівняння
    OptimizationResult result = service.schedule(date);

    out.println();
    out.print(TextTable.render("Optimizers", List.of(
            "Optimizer", "Buses", "Km", "Deadhead km", "Idle min", "Avg load %", "Conflicts",
            "Unassigned", "Cost", "Time ms"),
        List.of(row(greedy.name(), greedyResult), row(localSearch.name(), result))));
    out.println();
    out.print(TextTable.render("Trips on " + date + " (" + localSearch.name() + ")",
        List.of("Bus", "Departure", "Arrival", "Trip", "Route"), tripRows(tripService)));
    out.println();
    out.println(result.metrics().unassigned() == 0
        ? "All trips have a bus."
        : result.metrics().unassigned() + " trip(s) without a bus: "
            + result.schedule().unassignedDemandIds());
    out.println("Data in " + dataDir + " unchanged.");
    return result;
  }

  private static List<String> row(String name, OptimizationResult result) {
    ScheduleMetrics m = result.metrics();
    return List.of(
        name,
        String.valueOf(m.busesUsed()),
        decimal(m.totalDistanceKm()),
        decimal(m.deadheadKm()),
        String.valueOf(m.idleMinutes()),
        decimal(100 * m.avgLoadFactor()),
        String.valueOf(m.conflicts()),
        String.valueOf(m.unassigned()),
        decimal(result.cost()),
        String.valueOf(result.runtime().toMillis()));
  }

  // рейси без автобуса йдуть у кінці таблиці
  private List<List<String>> tripRows(TripService tripService) {
    List<List<String>> rows = new ArrayList<>();
    tripService.findByDate(date).stream()
        .sorted(Comparator.comparing((Trip t) -> !t.hasBus())
            .thenComparing(t -> t.hasBus() ? t.getBusId() : "")
            .thenComparing(Trip::departure))
        .forEach(t -> rows.add(List.of(
            t.hasBus() ? t.getBusId() : "-",
            t.departure().format(TIME),
            t.arrival().toLocalDate().equals(date)
                ? t.arrival().format(TIME)
                : t.arrival().format(TIME) + " +1d",
            t.getId(),
            t.getRoute().name())));
    return rows;
  }

  private static String decimal(double value) {
    return String.format(Locale.ROOT, "%.1f", value);
  }

  private static <T, ID> Repository<T, ID> copy(
      String name, Function<T, ID> id, Repository<T, ID> source) {
    Repository<T, ID> target = new InMemoryRepository<>(name, id);
    source.findAll().forEach(target::add);
    return target;
  }
}
