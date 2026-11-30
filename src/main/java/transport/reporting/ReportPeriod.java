package transport.reporting;

import java.time.LocalDate;
import java.util.Objects;
import transport.exception.ValidationException;

/** Період звіту за датою рейсу, обидві межі включно. */
public record ReportPeriod(LocalDate from, LocalDate to) {

  public ReportPeriod {
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    if (to.isBefore(from)) {
      throw new ValidationException("period ends before it starts: " + from + " - " + to);
    }
  }

  /** Усі дати. */
  public static ReportPeriod all() {
    return new ReportPeriod(LocalDate.MIN, LocalDate.MAX);
  }

  /** Один день. */
  public static ReportPeriod day(LocalDate date) {
    return new ReportPeriod(date, date);
  }

  public boolean contains(LocalDate date) {
    return !date.isBefore(from) && !date.isAfter(to);
  }

  @Override
  public String toString() {
    if (from.equals(LocalDate.MIN) && to.equals(LocalDate.MAX)) {
      return "all dates";
    }
    return from.equals(to) ? from.toString() : from + " - " + to;
  }
}
