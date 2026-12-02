package transport.reporting;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import transport.model.Bus;
import transport.model.Ticket;
import transport.model.Trip;
import transport.model.TripStatus;
import transport.repository.Repository;

/**
 * Автобуси (README §8): рейси, кілометраж, завантаження, час роботи. Рахуються рейси автобуса
 * за період, крім скасованих, а виконані (COMPLETED) виділені окремою колонкою.
 *
 * <p>Рейси автобуса, якого немає в репозиторії, пропускаються, тому підсумок може бути меншим за
 * кількість рейсів у звіті продажів. Час роботи це час у дорозі за маршрутом
 * ({@code totalDuration}), без обороту між рейсами. Квиток, міста якого не лягають на маршрут
 * рейсу, у завантаження не входить.
 */
public final class BusReport implements Report {

  /**
   * Завантаження це зайняті місце-кілометри до наявних: квиток займає лише свій відрізок
   * маршруту, а автобус має всі місця на весь маршрут.
   */
  public record BusStats(
      String busId,
      long trips,
      long completed,
      double distanceKm,
      double passengerKm,
      double seatKm,
      Duration workTime) {

    public double loadPercent() {
      return seatKm == 0 ? 0 : 100 * passengerKm / seatKm;
    }
  }

  private final ReportPeriod period;
  private final List<BusStats> byBus;
  private final BusStats total;

  public BusReport(
      Repository<Bus, String> buses,
      Repository<Trip, String> trips,
      Repository<Ticket, String> tickets,
      ReportPeriod period) {
    this.period = Objects.requireNonNull(period, "period");
    Map<String, List<Trip>> tripsByBus =
        trips
            .findAll(
                trip ->
                    trip.hasBus()
                        && trip.getStatus() != TripStatus.CANCELLED
                        && period.contains(trip.getDate()))
            .stream()
            .collect(Collectors.groupingBy(Trip::getBusId));
    Map<String, List<Ticket>> ticketsByTrip =
        tickets.findAll(Ticket::occupiesSeat).stream()
            .collect(Collectors.groupingBy(Ticket::getTripId));
    this.byBus =
        buses.findAll().stream()
            .map(
                bus ->
                    stats(bus, tripsByBus.getOrDefault(bus.getId(), List.of()), ticketsByTrip))
            .sorted(
                Comparator.comparingLong(BusStats::trips)
                    .reversed()
                    .thenComparing(BusStats::busId))
            .toList();
    this.total = sum(byBus);
  }

  /** Усі автобуси, від того, що виконав найбільше рейсів; автобус без рейсів теж у списку. */
  public List<BusStats> byBus() {
    return byBus;
  }

  public BusStats total() {
    return total;
  }

  public ReportPeriod period() {
    return period;
  }

  @Override
  public String title() {
    return "Buses, " + period;
  }

  @Override
  public List<String> columns() {
    return List.of("Bus", "Trips", "Completed", "Distance, km", "Load, %", "Work, h");
  }

  @Override
  public List<List<String>> rows() {
    List<List<String>> rows = new ArrayList<>();
    byBus.forEach(stats -> rows.add(row(stats)));
    rows.add(row(total));
    return rows;
  }

  private static List<String> row(BusStats s) {
    return List.of(
        s.busId(),
        String.valueOf(s.trips()),
        String.valueOf(s.completed()),
        decimal(s.distanceKm()),
        decimal(s.loadPercent()),
        decimal(s.workTime().toMinutes() / 60.0));
  }

  private static String decimal(double value) {
    return String.format(Locale.ROOT, "%.1f", value);
  }

  private static BusStats stats(
      Bus bus, List<Trip> trips, Map<String, List<Ticket>> ticketsByTrip) {
    double distance = 0;
    double passengerKm = 0;
    Duration work = Duration.ZERO;
    for (Trip trip : trips) {
      var route = trip.getRoute();
      distance += route.totalDistanceKm();
      work = work.plus(route.totalDuration());
      for (Ticket ticket : ticketsByTrip.getOrDefault(trip.getId(), List.of())) {
        if (route.servesDirection(ticket.getFromCityId(), ticket.getToCityId())) {
          passengerKm += route.distanceKm(ticket.getFromCityId(), ticket.getToCityId());
        }
      }
    }
    long completed = trips.stream().filter(t -> t.getStatus() == TripStatus.COMPLETED).count();
    return new BusStats(
        bus.getId(),
        trips.size(),
        completed,
        distance,
        passengerKm,
        distance * bus.getSeats(),
        work);
  }

  private static BusStats sum(List<BusStats> list) {
    return new BusStats(
        "Total",
        list.stream().mapToLong(BusStats::trips).sum(),
        list.stream().mapToLong(BusStats::completed).sum(),
        list.stream().mapToDouble(BusStats::distanceKm).sum(),
        list.stream().mapToDouble(BusStats::passengerKm).sum(),
        list.stream().mapToDouble(BusStats::seatKm).sum(),
        list.stream().map(BusStats::workTime).reduce(Duration.ZERO, Duration::plus));
  }
}
