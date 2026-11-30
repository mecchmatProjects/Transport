package transport.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static transport.reporting.ReportFixture.DAY_1;
import static transport.reporting.ReportFixture.DAY_2;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import transport.model.TicketStatus;
import transport.reporting.SalesReport.RouteSales;

class SalesReportTest {

  private final ReportFixture f = new ReportFixture();

  private SalesReport report(ReportPeriod period) {
    return new SalesReport(f.tickets, f.trips, period);
  }

  @Test
  void cancelledTicketsAreCountedSeparately() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "L1", "P2", "550", TicketStatus.USED);
    f.ticket("T3", "L1", "P3", "550", TicketStatus.CANCELLED);

    RouteSales lutsk = report(ReportPeriod.all()).byRoute().get(0);

    assertThat(lutsk).isEqualTo(
        new RouteSales(12, "Kyiv - Lutsk", 2, 1, 2, new BigDecimal("1100")));
  }

  @Test
  void passengerOnTwoRoutesIsCountedOnceInTotal() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "U1", "P1", "300", TicketStatus.SOLD);
    f.ticket("T3", "U1", "P2", "300", TicketStatus.SOLD);

    RouteSales total = report(ReportPeriod.all()).total();

    assertThat(total.tickets()).isEqualTo(3);
    assertThat(total.passengers()).isEqualTo(2);
    assertThat(total.revenue()).isEqualByComparingTo("1150");
  }

  @Test
  void routesGoFromTheMostPopular() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "U1", "P2", "300", TicketStatus.SOLD);
    f.ticket("T3", "U1", "P3", "300", TicketStatus.SOLD);

    assertThat(report(ReportPeriod.all()).byRoute())
        .extracting(RouteSales::routeNumber).containsExactly(7, 12);
  }

  @Test
  void periodFiltersByTripDate() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "L2", "P2", "550", TicketStatus.SOLD);

    SalesReport day2 = report(ReportPeriod.day(DAY_2));

    assertThat(day2.total().tickets()).isEqualTo(1);
    assertThat(day2.title()).isEqualTo("Sales, 2026-09-24");
    assertThat(report(new ReportPeriod(DAY_1, DAY_2)).total().tickets()).isEqualTo(2);
  }

  @Test
  void ticketOfMissingTripIsSkipped() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "GONE", "P2", "550", TicketStatus.SOLD);

    assertThat(report(ReportPeriod.all()).total().tickets()).isEqualTo(1);
  }

  @Test
  void noSalesGiveOnlyZeroTotal() {
    SalesReport report = report(ReportPeriod.day(LocalDate.of(2030, 1, 1)));

    assertThat(report.byRoute()).isEmpty();
    assertThat(report.rows()).containsExactly(
        List.of("Total", "0", "0.0", "0", "0", "0.00"));
  }

  @Test
  void renderAlignsColumnsAndEndsWithTotal() {
    f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.ticket("T2", "U1", "P2", "300", TicketStatus.SOLD);

    String[] lines = report(ReportPeriod.all()).render().split("\n");

    assertThat(lines[0]).isEqualTo("== Sales, all dates ==");
    assertThat(lines[1]).startsWith("Route ").endsWith("Revenue, UAH");
    assertThat(lines[lines.length - 1]).startsWith("Total").endsWith("850.00");
    assertThat(lines[3]).contains("50.0");
    assertThat(lines[3].length()).isEqualTo(lines[1].length());
  }
}
