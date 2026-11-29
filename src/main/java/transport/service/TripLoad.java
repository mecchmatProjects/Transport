package transport.service;

import java.util.Objects;
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.Luggage;
import transport.model.Route;
import transport.model.Ticket;
import transport.model.Trip;
import transport.repository.Repository;

/** Перевіряє, що автобус вміщує вже продані квитки й багаж на кожній ділянці рейсу. */
final class TripLoad {

  // Така сама похибка ваги, як у LuggageService
  private static final double LUGGAGE_EPS = 1e-9;

  private final Repository<Ticket, String> tickets;
  private final Repository<Luggage, String> luggage;

  TripLoad(Repository<Ticket, String> tickets, Repository<Luggage, String> luggage) {
    this.tickets = Objects.requireNonNull(tickets, "tickets");
    this.luggage = Objects.requireNonNull(luggage, "luggage");
  }

  void requireFits(Trip trip, Bus bus) {
    Route route = trip.getRoute();
    int segments = route.segments().size();
    int[] passengers = new int[segments];
    double[] kg = new double[segments];
    int maxSeat = 0;
    for (Ticket t : tickets.findAll(t -> t.getTripId().equals(trip.getId())
        && t.occupiesSeat())) {
      maxSeat = Math.max(maxSeat, t.getSeatNumber());
      int[] range = rangeOf(route, t.getFromCityId(), t.getToCityId());
      for (int s = range[0]; s < range[1]; s++) {
        passengers[s]++;
      }
    }
    for (Luggage l : luggage.findAll(l -> l.getTripId().equals(trip.getId())
        && l.occupiesCapacity())) {
      int[] range = rangeOf(route, l.getFromCityId(), l.getToCityId());
      for (int s = range[0]; s < range[1]; s++) {
        kg[s] += l.getWeightKg();
      }
    }
    for (int s = 0; s < segments; s++) {
      if (passengers[s] > bus.getSeats()) {
        throw new ValidationException("bus " + bus.getId() + " has " + bus.getSeats()
            + " seats, trip " + trip.getId() + " has " + passengers[s] + " passengers on segment "
            + s);
      }
      if (kg[s] > bus.getLuggageCapacityKg() + LUGGAGE_EPS) {
        throw new ValidationException("bus " + bus.getId() + " holds "
            + bus.getLuggageCapacityKg() + " kg of luggage, trip " + trip.getId() + " has "
            + kg[s] + " kg on segment " + s);
      }
    }
    if (maxSeat > bus.getSeats()) {
      throw new ValidationException("bus " + bus.getId() + " has " + bus.getSeats()
          + " seats, trip " + trip.getId() + " has a ticket for seat " + maxSeat);
    }
  }

  // Запис з містами поза маршрутом (зіпсований JSON) займає весь рейс, як і в сервісах продажу
  private static int[] rangeOf(Route route, String fromCityId, String toCityId) {
    return route.servesDirection(fromCityId, toCityId)
        ? route.stopRange(fromCityId, toCityId)
        : new int[] {0, route.segments().size()};
  }
}
