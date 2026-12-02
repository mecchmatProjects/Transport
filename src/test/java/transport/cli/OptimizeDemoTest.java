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
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import transport.exception.ValidationException;
import transport.optimization.OptimizationResult;

class OptimizeDemoTest {

  private static final Path DATA = Path.of("data");
  private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8);

  private OptimizationResult run(LocalDate date) {
    return new OptimizeDemo(DATA, out, date).run();
  }

  private String text() {
    return buffer.toString(StandardCharsets.UTF_8);
  }

  @Test
  void seedDataGetScheduleWithoutConflicts() {
    OptimizationResult result = run(DAY);

    assertThat(result.metrics().conflicts()).isZero();
    assertThat(result.metrics().busesUsed()).isPositive();
    assertThat(text()).contains("Schedule for 2026-12-01:", "== Optimizers ==",
        "== Trips on 2026-12-01 (LocalSearch) ==", "Data in data unchanged.");
    assertThat(text()).containsPattern("(?m)^Greedy +\\d+ ");
    assertThat(text()).containsPattern("(?m)^LocalSearch +\\d+ ");
  }

  @Test
  void localSearchIsNotWorseThanGreedyOnSeedData() {
    run(DAY);

    double greedy = costOf("Greedy");
    double localSearch = costOf("LocalSearch");
    assertThat(localSearch).isLessThanOrEqualTo(greedy);
  }

  @Test
  void tripTableMatchesSchedule() {
    OptimizationResult result = run(DAY);

    long assigned = result.schedule().usedBusIds().stream()
        .mapToLong(bus -> result.schedule().assignmentsOf(bus).size())
        .sum();
    String trips = text().substring(text().indexOf("== Trips on"));
    assertThat(trips.lines().filter(l -> l.matches("^[A-Z]{2}\\d{4}[A-Z]{2} +\\d\\d:\\d\\d .*")))
        .hasSize((int) assigned);
    assertThat(trips.lines().filter(l -> l.matches("^- +\\d\\d:\\d\\d .*")))
        .hasSize(result.metrics().unassigned());
  }

  @Test
  void dataFilesStayUnchanged() throws IOException {
    Map<Path, byte[]> before = snapshot(DATA);

    run(DAY);

    Map<Path, byte[]> after = snapshot(DATA);
    assertThat(after.keySet()).isEqualTo(before.keySet());
    before.forEach((file, bytes) ->
        assertThat(after.get(file)).as(file.toString()).isEqualTo(bytes));
  }

  @Test
  void dateArgument() {
    assertThat(Main.date(new String[] {"optimize", "data", "2026-12-01"})).isEqualTo(DAY);
    assertThat(Main.date(new String[] {"optimize"})).isEqualTo(LocalDate.now());
    assertThatThrownBy(() -> Main.date(new String[] {"optimize", "data", "1.12"}))
        .isInstanceOf(ValidationException.class);
  }

  private double costOf(String optimizer) {
    String line = text().lines()
        .filter(l -> l.startsWith(optimizer + " "))
        .findFirst()
        .orElseThrow();
    String[] cells = line.trim().split(" +");
    return Double.parseDouble(cells[cells.length - 2]);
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
