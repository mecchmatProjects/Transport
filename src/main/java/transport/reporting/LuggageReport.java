package transport.reporting;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import transport.model.Luggage;
import transport.model.LuggageStatus;
import transport.model.PassengerLuggage;
import transport.model.Shipment;
import transport.model.Trip;
import transport.repository.Repository;

/** Багаж за видами (README §8): кількість, вага, виручка, доставлено, в дорозі. */
public final class LuggageReport implements Report {

  public static final String PASSENGER = "Passenger luggage";
  public static final String SHIPMENT = "Shipment";

  /** Вага, виручка й items без скасованого; inTransit — уже в автобусі: LOADED і IN_TRANSIT. */
  public record KindStats(
      String kind,
      long items,
      double weightKg,
      BigDecimal revenue,
      long delivered,
      long inTransit,
      long cancelled) {}

  private final ReportPeriod period;
  private final List<KindStats> byKind;
  private final KindStats total;

  public LuggageReport(
      Repository<Luggage, String> luggage, Repository<Trip, String> trips, ReportPeriod period) {
    this.period = Objects.requireNonNull(period, "period");
    Set<String> tripIds = trips.findAll(trip -> period.contains(trip.getDate())).stream()
        .map(Trip::getId).collect(Collectors.toSet());
    List<Luggage> inPeriod = luggage.findAll(item -> tripIds.contains(item.getTripId()));
    this.byKind = List.of(PASSENGER, SHIPMENT).stream()
        .map(kind -> stats(kind, inPeriod.stream().filter(l -> kindOf(l).equals(kind)).toList()))
        .toList();
    this.total = stats("Total", inPeriod);
  }

  /** Окремо багаж пасажирів і окремі відправлення, завжди обидва рядки. */
  public List<KindStats> byKind() {
    return byKind;
  }

  public KindStats total() {
    return total;
  }

  public ReportPeriod period() {
    return period;
  }

  @Override
  public String title() {
    return "Luggage, " + period;
  }

  @Override
  public List<String> columns() {
    return List.of("Kind", "Items", "Weight, kg", "Revenue, UAH", "Delivered", "In transit",
        "Cancelled");
  }

  @Override
  public List<List<String>> rows() {
    List<List<String>> rows = new ArrayList<>();
    byKind.forEach(k -> rows.add(row(k)));
    rows.add(row(total));
    return rows;
  }

  private static List<String> row(KindStats k) {
    return List.of(k.kind(), String.valueOf(k.items()), TextTable.kg(k.weightKg()),
        TextTable.money(k.revenue()), String.valueOf(k.delivered()),
        String.valueOf(k.inTransit()), String.valueOf(k.cancelled()));
  }

  private static String kindOf(Luggage item) {
    return switch (item) {
      case PassengerLuggage p -> PASSENGER;
      case Shipment s -> SHIPMENT;
    };
  }

  private static KindStats stats(String kind, List<Luggage> items) {
    List<Luggage> active = items.stream().filter(Luggage::occupiesCapacity).toList();
    return new KindStats(
        kind,
        active.size(),
        active.stream().mapToDouble(Luggage::getWeightKg).sum(),
        active.stream().map(Luggage::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add),
        count(items, LuggageStatus.DELIVERED),
        count(items, LuggageStatus.LOADED) + count(items, LuggageStatus.IN_TRANSIT),
        items.size() - active.size());
  }

  private static long count(List<Luggage> items, LuggageStatus status) {
    return items.stream().filter(l -> l.getStatus() == status).count();
  }
}
