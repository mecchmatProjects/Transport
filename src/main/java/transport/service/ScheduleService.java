package transport.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import transport.exception.ScheduleConflictException;
import transport.model.Bus;
import transport.model.Route;
import transport.model.ScheduleTemplate;
import transport.model.TimeWindow;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.optimization.Assignment;
import transport.optimization.CityGraph;
import transport.optimization.Conflict;
import transport.optimization.ConflictChecker;
import transport.optimization.OptimizationResult;
import transport.optimization.ProblemInstance;
import transport.optimization.Schedule;
import transport.optimization.ScheduleConstraints;
import transport.optimization.ScheduleOptimizer;
import transport.optimization.TripDemand;
import transport.repository.Repository;

/** Шаблони розкладу на день, оптимізатор і автобуси в рейсах. */
public class ScheduleService {

  // 16 годин роботи автобуса за добу: на міжміських рейсах два водії. Маршрути data/ йдуть по
  // 6-10 годин, тож з меншим лімітом автобус не встигає повернутись тим самим днем
  public static final ScheduleConstraints DEFAULT_CONSTRAINTS =
      new ScheduleConstraints(Duration.ofMinutes(30), Duration.ofHours(16), 70);

  private final Repository<Route, Integer> routes;
  private final Repository<Bus, String> buses;
  private final Repository<ScheduleTemplate, String> templates;
  private final TripService trips;
  private final ScheduleOptimizer optimizer;
  private final ScheduleConstraints constraints;

  public ScheduleService(
      Repository<Route, Integer> routes,
      Repository<Bus, String> buses,
      Repository<ScheduleTemplate, String> templates,
      TripService trips,
      ScheduleOptimizer optimizer,
      ScheduleConstraints constraints) {
    this.routes = Objects.requireNonNull(routes, "routes");
    this.buses = Objects.requireNonNull(buses, "buses");
    this.templates = Objects.requireNonNull(templates, "templates");
    this.trips = Objects.requireNonNull(trips, "trips");
    this.optimizer = Objects.requireNonNull(optimizer, "optimizer");
    this.constraints = Objects.requireNonNull(constraints, "constraints");
  }

  /** Рейси за шаблонами на дату; рейси, що вже не SCHEDULED, не плануються. */
  public ProblemInstance problemFor(LocalDate date) {
    Map<String, Trip> existing = existingOn(date);
    List<ScheduleTemplate> all = templates.findAll();
    int soldPriority = all.stream().mapToInt(ScheduleTemplate::priority).max().orElse(0) + 1;
    List<TripDemand> demands = new ArrayList<>();
    for (ScheduleTemplate template : all) {
      Route route = routes.getById(template.routeNumber());
      for (Trip trip : template.tripsOn(date, route)) {
        Trip stored = existing.get(trip.getId());
        if (stored == null || stored.getStatus() == TripStatus.SCHEDULED) {
          int passengers = template.expectedPassengers();
          double luggageKg = template.expectedLuggageKg();
          LocalDateTime preferred = trip.departure();
          Duration flex = withinDay(preferred, template.flex());
          int priority = template.priority();
          if (stored != null) {
            TripLoad.Sold sold = trips.soldLoad(trip.getId());
            passengers = Math.max(passengers, sold.seatsNeeded());
            luggageKg = Math.max(luggageKg, sold.luggageKg());
            if (sold.seatsNeeded() > 0 || sold.luggageKg() > 0) {
              // час уже продано, тож рейс не зсуваємо і розглядаємо першим
              preferred = stored.departure();
              flex = Duration.ZERO;
              priority = soldPriority;
            }
          }
          demands.add(
              new TripDemand(
                  trip.getId(), route, preferred, flex, priority, passengers, luggageKg));
        }
      }
    }
    Set<String> planned = demands.stream().map(TripDemand::id).collect(Collectors.toSet());
    CityGraph graph = CityGraph.fromRoutes(routes.findAll());
    List<Bus> available =
        buses.findAll().stream().map(bus -> withBusyPeriods(bus, planned, graph)).toList();
    return new ProblemInstance(graph, available, demands, constraints);
  }

  // рейс не переходить на іншу дату, бо id і дата рейсу беруться з шаблону
  private static Duration withinDay(LocalDateTime departure, Duration flex) {
    LocalDateTime dayStart = departure.toLocalDate().atStartOfDay();
    Duration toStart = Duration.between(dayStart, departure);
    Duration toEnd = Duration.between(departure, dayStart.plusDays(1)).minusMinutes(1);
    Duration limit = toStart.compareTo(toEnd) < 0 ? toStart : toEnd;
    return flex.compareTo(limit) < 0 ? flex : limit;
  }

  // рейси автобуса, які не плануємо зараз, наприклад з попередньої доби, блокують його як ремонт
  private Bus withBusyPeriods(Bus bus, Set<String> planned, CityGraph graph) {
    List<TimeWindow> periods = new ArrayList<>(bus.getUnavailablePeriods());
    for (Trip trip : trips.findByBus(bus.getId())) {
      if (!planned.contains(trip.getId()) && BusService.isActive(trip)) {
        periods.add(blockedBy(trip, bus.getDepotCityId(), graph));
      }
    }
    return new Bus(
        bus.getId(),
        bus.getModel(),
        bus.getSeats(),
        bus.getLuggageCapacityKg(),
        bus.getDepotCityId(),
        bus.getStatus(),
        periods);
  }

  /**
   * Складає розклад на дату і записує його в рейси. Повторний виклик перепланує рейси, які ще
   * SCHEDULED. Рейс, якому не знайшовся автобус, створюється без автобуса. Автобуси, зайняті
   * рейсами інших дат, не призначаються.
   */
  public OptimizationResult schedule(LocalDate date) {
    Map<String, Trip> existing = existingOn(date);
    ProblemInstance problem = problemFor(date);
    OptimizationResult result = optimizer.optimize(problem);
    apply(problem, result.schedule(), existing);
    return result;
  }

  // оптимізатор стартує автобус з депо, тож блокуємо і перегін депо - рейс, і розворот
  private TimeWindow blockedBy(Trip trip, String depotCityId, CityGraph graph) {
    double speed = constraints.avgSpeedKmh();
    int toOrigin = graph.deadheadMinutes(depotCityId, trip.getRoute().origin().id(), speed);
    int toDepot = graph.deadheadMinutes(trip.getRoute().destination().id(), depotCityId, speed);
    TimeWindow window = trip.timeWindow();
    return new TimeWindow(
        window.start().minus(constraints.minTurnaround()).minusMinutes(toOrigin),
        window.end().plus(constraints.minTurnaround()).plusMinutes(toDepot));
  }

  private void apply(ProblemInstance problem, Schedule schedule, Map<String, Trip> existing) {
    // перевіряємо до будь-яких змін, щоб при відмові рейси лишились як були
    List<Conflict> conflicts = new ConflictChecker().check(schedule, problem);
    if (!conflicts.isEmpty()) {
      throw new ScheduleConflictException(
          "optimizer returned a conflicting schedule: " + conflicts);
    }
    // старі автобуси знімаємо наперед, щоб нове призначення не впиралось у них
    for (TripDemand demand : problem.demands()) {
      Trip stored = existing.get(demand.id());
      if (stored != null && stored.hasBus()) {
        trips.unassignBus(demand.id());
      }
    }
    for (TripDemand demand : problem.demands()) {
      Assignment assignment = schedule.assignmentOf(demand.id()).orElse(null);
      LocalDateTime departure =
          assignment != null ? assignment.departure() : demand.preferredDeparture();
      Trip stored = existing.get(demand.id());
      if (stored == null) {
        trips.create(
            new Trip(
                demand.id(), demand.route(), departure.toLocalDate(), departure.toLocalTime()));
      } else if (assignment != null && !stored.departure().equals(departure)) {
        move(stored, departure);
      }
      if (assignment != null) {
        trips.assignBus(demand.id(), assignment.busId());
      }
    }
  }

  private void move(Trip stored, LocalDateTime departure) {
    trips.update(
        new Trip(
            stored.getId(),
            stored.getRoute(),
            stored.getDate(),
            departure.toLocalTime(),
            null,
            stored.getStatus()));
  }

  private Map<String, Trip> existingOn(LocalDate date) {
    return trips.findByDate(date).stream()
        .collect(Collectors.toMap(Trip::getId, Function.identity()));
  }
}
