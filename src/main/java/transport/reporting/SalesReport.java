package transport.reporting;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import transport.model.Ticket;
import transport.model.TicketStatus;
import transport.model.Trip;
import transport.repository.Repository;

/** Продажі квитків за маршрутами (README §8): квитки, пасажири, виручка, популярність. */
public final class SalesReport implements Report {

  /** Продажі маршруту; скасовані квитки не входять ні в квитки, ні в пасажирів, ні у виручку. */
  public record RouteSales(
      int routeNumber,
      String routeName,
      long tickets,
      long cancelled,
      long passengers,
      BigDecimal revenue) {}

  private final ReportPeriod period;
  private final List<RouteSales> byRoute;
  private final RouteSales total;

  public SalesReport(
      Repository<Ticket, String> tickets, Repository<Trip, String> trips, ReportPeriod period) {
    this.period = Objects.requireNonNull(period, "period");
    Map<String, Trip> tripById = trips.findAll(trip -> period.contains(trip.getDate())).stream()
        .collect(Collectors.toMap(Trip::getId, Function.identity()));
    // квиток, чий рейс поза періодом або відсутній, у звіт не потрапляє
    List<Ticket> inPeriod = tickets.findAll(ticket -> tripById.containsKey(ticket.getTripId()));
    Map<Integer, List<Ticket>> grouped = inPeriod.stream()
        .collect(Collectors.groupingBy(t -> tripById.get(t.getTripId()).getRoute().number()));
    this.byRoute = grouped.values().stream()
        .map(list -> {
          var route = tripById.get(list.get(0).getTripId()).getRoute();
          return sales(route.number(), route.name(), list);
        })
        .sorted(Comparator.comparingLong(RouteSales::tickets).reversed()
            .thenComparingInt(RouteSales::routeNumber))
        .toList();
    this.total = sales(0, "Total", inPeriod);
  }

  /** Маршрути від найпопулярнішого за кількістю квитків. */
  public List<RouteSales> byRoute() {
    return byRoute;
  }

  /** Підсумок; пасажир на кількох маршрутах рахується один раз. */
  public RouteSales total() {
    return total;
  }

  public ReportPeriod period() {
    return period;
  }

  @Override
  public String title() {
    return "Sales, " + period;
  }

  @Override
  public List<String> columns() {
    return List.of("Route", "Tickets", "Share, %", "Cancelled", "Passengers", "Revenue, UAH");
  }

  @Override
  public List<List<String>> rows() {
    List<List<String>> rows = new ArrayList<>();
    byRoute.forEach(r -> rows.add(row(r.routeNumber() + " " + r.routeName(), r)));
    rows.add(row(total.routeName(), total));
    return rows;
  }

  private List<String> row(String name, RouteSales r) {
    return List.of(name, String.valueOf(r.tickets()), share(r.tickets()),
        String.valueOf(r.cancelled()), String.valueOf(r.passengers()),
        TextTable.money(r.revenue()));
  }

  private String share(long tickets) {
    if (total.tickets() == 0) {
      return "0.0";
    }
    return BigDecimal.valueOf(tickets * 100)
        .divide(BigDecimal.valueOf(total.tickets()), 1, RoundingMode.HALF_UP)
        .toPlainString();
  }

  private static RouteSales sales(int number, String name, List<Ticket> tickets) {
    List<Ticket> sold = tickets.stream().filter(t -> t.getStatus() != TicketStatus.CANCELLED)
        .toList();
    long passengers = sold.stream().map(t -> t.getPassenger().id()).distinct().count();
    BigDecimal revenue = sold.stream().map(Ticket::getPrice)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
    return new RouteSales(number, name, sold.size(), tickets.size() - sold.size(), passengers,
        revenue);
  }
}
