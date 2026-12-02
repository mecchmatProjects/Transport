package transport.service;

import java.util.List;
import java.util.Objects;
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.City;
import transport.model.Luggage;
import transport.model.Ticket;
import transport.model.TimeWindow;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.repository.Repository;

public class BusService extends AbstractCrudService<Bus, String> {

  private final Repository<City, String> cities;
  private final Repository<Trip, String> trips;
  private final TripLoad load;

  public BusService(
      Repository<Bus, String> buses,
      Repository<City, String> cities,
      Repository<Trip, String> trips,
      Repository<Ticket, String> tickets,
      Repository<Luggage, String> luggage) {
    super(buses);
    this.cities = Objects.requireNonNull(cities, "cities");
    this.trips = Objects.requireNonNull(trips, "trips");
    this.load = new TripLoad(tickets, luggage);
  }

  /** Автобуси, справні й вільні від ремонту та інших активних рейсів у цьому вікні. */
  public List<Bus> available(TimeWindow window) {
    Objects.requireNonNull(window, "window");
    return list().stream()
        .filter(bus -> bus.isAvailableFor(window))
        .filter(bus -> activeTripsOf(bus.getId()).stream()
            .noneMatch(trip -> trip.timeWindow().overlaps(window)))
        .toList();
  }

  /** Копії рейсів автобуса, які ще не завершені й не скасовані. */
  public List<Trip> activeTripsOf(String busId) {
    return trips.findAll(trip -> busId.equals(trip.getBusId()) && isActive(trip)).stream()
        .map(TripService::copyOf)
        .toList();
  }

  @Override
  protected void validate(Bus bus) {
    Objects.requireNonNull(bus, "bus");
    if (!cities.existsById(bus.getDepotCityId())) {
      throw new ValidationException(
          "bus " + bus.getId() + ": unknown depot city " + bus.getDepotCityId());
    }
  }

  // Ремонт чи період недоступності не може припасти на рейс, з якого автобус не знято, а менший
  // автобус має вмістити вже продане на кожному активному рейсі
  @Override
  protected void beforeUpdate(Bus existing, Bus updated) {
    List<Trip> active =
        trips.findAll(trip -> existing.getId().equals(trip.getBusId()) && isActive(trip));
    for (Trip trip : active) {
      if (!updated.isAvailableFor(trip.timeWindow())) {
        throw new ValidationException("bus " + existing.getId() + " is assigned to trip "
            + trip.getId() + " at " + trip.departure() + ", unassign it or cancel the trip first");
      }
    }
    if (updated.getSeats() < existing.getSeats()
        || updated.getLuggageCapacityKg() < existing.getLuggageCapacityKg()) {
      active.forEach(trip -> load.requireFits(trip, updated));
    }
  }

  // Завершені й скасовані рейси теж тримають busId, на них спираються звіти
  @Override
  protected void beforeDelete(Bus bus) {
    String id = bus.getId();
    trips.findAll(trip -> id.equals(trip.getBusId())).stream().findFirst().ifPresent(trip -> {
      throw new ValidationException("bus " + id + " is referenced by trip " + trip.getId());
    });
  }

  @Override
  protected Bus copy(Bus bus) {
    return new Bus(bus.getId(), bus.getModel(), bus.getSeats(), bus.getLuggageCapacityKg(),
        bus.getDepotCityId(), bus.getStatus(), bus.getUnavailablePeriods());
  }

  static boolean isActive(Trip trip) {
    return trip.getStatus() == TripStatus.SCHEDULED || trip.getStatus() == TripStatus.IN_PROGRESS;
  }
}
