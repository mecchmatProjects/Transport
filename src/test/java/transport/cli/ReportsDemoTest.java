package transport.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import transport.exception.ValidationException;
import transport.reporting.ReportPeriod;

class ReportsDemoTest {

  private static final Path DATA = Path.of("data");

  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8);

  private String run(ReportPeriod period) {
    new ReportsDemo(DATA, out, period).run();
    return buffer.toString(StandardCharsets.UTF_8);
  }

  @Test
  void seedDataGetDemoSalesLuggageAndBusReports() {
    String text = run(ReportPeriod.all());

    assertThat(text).contains("selling demo trips in memory");
    assertThat(text)
        .contains("== Sales, all dates ==", "== Luggage, all dates ==", "== Buses, all dates ==");
    assertThat(text).containsPattern("(?m)^Total +6 +100\\.0 +1 +5 ");
    assertThat(text).containsPattern("(?m)^Shipment +2 +19\\.5 .* 1 +1 +1$");
  }

  @Test
  void busReportCountsDemoTripsAndOneCompleted() {
    String text = run(ReportPeriod.all());

    assertThat(text).containsPattern("(?m)^Total +3 +1 +1290\\.0 ");
  }

  @Test
  void periodOfOneDayKeepsOnlyItsTrips() {
    String text = run(ReportPeriod.day(ReportsDemo.DAY_2));

    assertThat(text).contains("== Sales, 2026-12-02 ==");
    assertThat(text).containsPattern("(?m)^Total +1 +100\\.0 +0 +1 ");
  }

  @Test
  void dataFilesStayUnchanged() throws IOException {
    Map<Path, byte[]> before = snapshot(DATA);

    run(ReportPeriod.all());

    Map<Path, byte[]> after = snapshot(DATA);
    assertThat(after.keySet()).isEqualTo(before.keySet());
    before.forEach((file, bytes) ->
        assertThat(after.get(file)).as(file.toString()).isEqualTo(bytes));
  }

  @Test
  void periodArguments() {
    assertThat(Main.period(new String[] {"reports"})).isEqualTo(ReportPeriod.all());
    assertThat(Main.period(new String[] {"reports", "data", "2026-12-01"}))
        .isEqualTo(ReportPeriod.day(ReportsDemo.DAY_1));
    assertThat(Main.period(new String[] {"reports", "data", "2026-12-01", "2026-12-02"}))
        .isEqualTo(new ReportPeriod(ReportsDemo.DAY_1, ReportsDemo.DAY_2));
    assertThatThrownBy(() -> Main.period(new String[] {"reports", "data", "1.12"}))
        .isInstanceOf(ValidationException.class);
  }

  private static Map<Path, byte[]> snapshot(Path root) throws IOException {
    Map<Path, byte[]> files = new TreeMap<>();
    try (Stream<Path> walk = Files.walk(root)) {
      walk.filter(Files::isRegularFile).forEach(f -> files.put(root.relativize(f), read(f)));
    }
    return files;
  }

  private static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
