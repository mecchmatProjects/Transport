package transport.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import transport.exception.ValidationException;

class ReportPeriodTest {

  private static final LocalDate FROM = LocalDate.of(2026, 12, 1);
  private static final LocalDate TO = LocalDate.of(2026, 12, 3);

  @Test
  void bothEndsAreIncluded() {
    ReportPeriod period = new ReportPeriod(FROM, TO);

    assertThat(period.contains(FROM)).isTrue();
    assertThat(period.contains(TO)).isTrue();
    assertThat(period.contains(TO.plusDays(1))).isFalse();
    assertThat(period.contains(FROM.minusDays(1))).isFalse();
  }

  @Test
  void endBeforeStartIsRejected() {
    assertThatThrownBy(() -> new ReportPeriod(TO, FROM))
        .isInstanceOf(ValidationException.class);
  }

  @Test
  void printsReadably() {
    assertThat(ReportPeriod.all()).hasToString("all dates");
    assertThat(ReportPeriod.day(FROM)).hasToString("2026-12-01");
    assertThat(new ReportPeriod(FROM, TO)).hasToString("2026-12-01 - 2026-12-03");
  }
}
