package transport.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import transport.repository.json.JsonStorage;

class StorageDemoTest {

  private static final Path DATA = Path.of("data");

  @TempDir Path workDir;

  private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
  private final PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8);

  @Test
  void allChecksPassOnSeedData() {
    boolean ok = new StorageDemo(DATA, workDir, out).run();

    String text = output();
    assertThat(ok).isTrue();
    assertThat(text).contains("Result: 5/5 checks OK");
    assertThat(text).doesNotContain("FAIL");
    assertThat(text).contains("REJECTED: city DEMO-CITY is the depot of bus DEMO-BUS");
  }

  @Test
  void workDirEndsWithTheSameRecordsAsData() {
    new StorageDemo(DATA, workDir, out).run();

    JsonStorage data = JsonStorage.open(DATA);
    JsonStorage copy = JsonStorage.open(workDir);
    assertThat(copy.cities().count()).isEqualTo(data.cities().count());
    assertThat(copy.buses().count()).isEqualTo(data.buses().count());
    assertThat(copy.cities().existsById("DEMO-CITY")).isFalse();
  }

  @Test
  void secondRunStartsFromCleanCopy() throws IOException {
    Files.createDirectories(workDir);
    Files.writeString(workDir.resolve("cities.json"), "not json");
    Files.writeString(workDir.resolve("leftover.txt"), "old run");

    boolean ok = new StorageDemo(DATA, workDir, out).run();

    assertThat(ok).isTrue();
    assertThat(workDir.resolve("leftover.txt")).doesNotExist();
  }

  private String output() {
    return buffer.toString(StandardCharsets.UTF_8);
  }
}
