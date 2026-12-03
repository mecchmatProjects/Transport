package transport.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static transport.reporting.ReportFixture.DAY_1;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import transport.model.LuggageStatus;
import transport.model.Ticket;
import transport.model.TicketStatus;
import transport.reporting.LuggageReport.KindStats;

class LuggageReportTest {

  private final ReportFixture f = new ReportFixture();

  private LuggageReport report(ReportPeriod period) {
    return new LuggageReport(f.luggage, f.trips, period);
  }

  @Test
  void passengerLuggageAndShipmentsAreSeparateRows() {
    Ticket ticket = f.ticket("T1", "L1", "P1", "550", TicketStatus.SOLD);
    f.passengerLuggage("B1", ticket, 18, "40", LuggageStatus.REGISTERED);
    f.shipment("S1", "L1", 12, "30", LuggageStatus.DELIVERED);
    f.shipment("S2", "U1", 7.5, "20", LuggageStatus.IN_TRANSIT);

    LuggageReport report = report(ReportPeriod.all());

    assertThat(report.byKind()).containsExactly(
        new KindStats(LuggageReport.PASSENGER, 1, 18, new BigDecimal("40"), 0, 0, 0),
        new KindStats(LuggageReport.SHIPMENT, 2, 19.5, new BigDecimal("50"), 1, 1, 0));
  }

  @Test
  void cancelledItemsDoNotAddWeightOrRevenue() {
    f.shipment("S1", "L1", 12, "30", LuggageStatus.LOADED);
    f.shipment("S2", "L1", 40, "90", LuggageStatus.CANCELLED);

    KindStats total = report(ReportPeriod.all()).total();

    assertThat(total.items()).isEqualTo(1);
    assertThat(total.weightKg()).isEqualTo(12);
    assertThat(total.revenue()).isEqualByComparingTo("30");
    assertThat(total.cancelled()).isEqualTo(1);
    assertThat(total.inTransit()).isEqualTo(1);
  }

  // LOADED уже в автобусі, ARRIVED чекає видачі
  @Test
  void inTransitCountsLoadedButNotArrived() {
    f.shipment("S1", "L1", 1, "1", LuggageStatus.REGISTERED);
    f.shipment("S2", "L1", 1, "1", LuggageStatus.LOADED);
    f.shipment("S3", "L1", 1, "1", LuggageStatus.IN_TRANSIT);
    f.shipment("S4", "L1", 1, "1", LuggageStatus.ARRIVED);
    f.shipment("S5", "L1", 1, "1", LuggageStatus.DELIVERED);

    KindStats total = report(ReportPeriod.all()).total();

    assertThat(total.inTransit()).isEqualTo(2);
    assertThat(total.delivered()).isEqualTo(1);
    assertThat(total.items()).isEqualTo(5);
  }

  @Test
  void periodFiltersByTripDate() {
    f.shipment("S1", "L1", 12, "30", LuggageStatus.REGISTERED);
    f.shipment("S2", "L2", 5, "10", LuggageStatus.REGISTERED);

    KindStats total = report(ReportPeriod.day(DAY_1)).total();

    assertThat(total.items()).isEqualTo(1);
    assertThat(total.weightKg()).isEqualTo(12);
  }

  @Test
  void emptyReportStillHasBothKindsAndTotal() {
    LuggageReport report = report(ReportPeriod.all());

    assertThat(report.rows()).extracting(row -> row.get(0))
        .containsExactly(LuggageReport.PASSENGER, LuggageReport.SHIPMENT, "Total");
    assertThat(report.render()).contains("0.0", "0.00");
  }
}
