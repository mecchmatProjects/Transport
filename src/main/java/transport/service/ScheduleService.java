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
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.Route;
import transport.model.ScheduleTemplate;
import transport.model.TimeWindow;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.optimization.Assignment;
import transport.optimization.CityGraph;
import transport.optimization.OptimizationResult;
import transport.optimization.ProblemInstance;
import transport.optimization.Schedule;
import transport.optimization.ScheduleConstraints;
import transport.optimization.ScheduleOptimizer;
import transport.optimization.TripDemand;
import transport.repository.Repository;

/** Шаблони розкладу на день, оптимізатор і автобуси в рейсах. */
public class ScheduleService {

  public static final ScheduleConstraints DEFAULT_CONSTRAINTS =
      new ScheduleConstraints(Duration.ofMinutes(30), Duration.ofHours(10), 70);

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
    List<TripDemand> demands = new ArrayList<>();
    for (ScheduleTemplate template : templates.findAll()) {
      Route route = routes.getById(template.routeNumber());
      for (Trip trip : template.tripsOn(date, route)) {
        Trip stored = existing.get(trip.getId());
        if (stored == null || stored.getStatus() == TripStatus.SCHEDULED) {
          demands.add(
              new TripDemand(
                  trip.getId(),
                  route,
                  trip.departure(),
                  template.flex(),
                  template.priority(),
                  template.expectedPassengers(),
                  template.expectedLuggageKg()));
        }
      }
    }
    Set<String> planned = demands.stream().map(TripDemand::id).collect(Collectors.toSet());
    List<Bus> available =
        buses.findAll().stream().map(bus -> withBusyPeriods(bus, planned)).toList();
    return new ProblemInstance(
        CityGraph.fromRoutes(routes.findAll()), available, demands, constraints);
  }

  // рейси автобуса, які не плануємо зараз, наприклад з попередньої доби, блокують його як ремонт
  private Bus withBusyPeriods(Bus bus, Set<String> planned) {
    List<TimeWindow> periods = new ArrayList<>(bus.getUnavailablePeriods());
    for (Trip trip : trips.findByBus(bus.getId())) {
      if (!planned.contains(trip.getId()) && BusService.isActive(trip)) {
        periods.add(trip.timeWindow());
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

  private void apply(ProblemInstance problem, Schedule schedule, Map<String, Trip> existing) {
    // перевіряємо до будь-яких змін, щоб при відмові рейси лишились як були
    for (TripDemand demand : problem.demands()) {
      Trip stored = existing.get(demand.id());
      Assignment assignment = schedule.assignmentOf(demand.id()).orElse(null);
      if (stored != null
          && assignment != null
          && !stored.getDate().equals(assignment.departure().toLocalDate())) {
        throw new ValidationException("trip " + stored.getId() + " would move to another day");
      }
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
