package transport.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import transport.exception.TransportException;
import transport.exception.ValidationException;
import transport.model.Bus;
import transport.model.City;
import transport.repository.json.JsonStorage;
import transport.service.BusService;
import transport.service.CityService;

/** Збереження в JSON: зміни через сервіси в копії даних, перевірка після повторного читання. */
final class StorageDemo {

  static final Path DEFAULT_WORK_DIR = Path.of("target", "storage-demo");

  private static final City CITY = new City("DEMO-CITY", "Demo City", 49.0, 31.0);
  private static final String BUS_ID = "DEMO-BUS";

  private final Path dataDir;
  private final Path workDir;
  private final PrintStream out;

  StorageDemo(Path dataDir, PrintStream out) {
    this(dataDir, DEFAULT_WORK_DIR, out);
  }

  StorageDemo(Path dataDir, Path workDir, PrintStream out) {
    this.dataDir = dataDir;
    this.workDir = workDir;
    this.out = out;
  }

  /** Повертає {@code true}, якщо всі перевірки пройшли. */
  boolean run() {
    out.println("== Transport demo: storage ==");
    Map<String, byte[]> original = snapshot(dataDir);
    copyData();
    out.println("Copied " + original.size() + " JSON files from " + dataDir + " to " + workDir
        + "; " + dataDir + " itself is not changed");

    JsonStorage start = JsonStorage.open(workDir);
    long cities = start.cities().count();
    long buses = start.buses().count();
    List<CaseResult> results = new ArrayList<>();

    step("1. Create city " + CITY.id() + " through CityService");
    cityService(start).create(CITY);
    JsonStorage reloaded = reopen();
    results.add(new CaseResult(1, "City saved to cities.json", "found after reload",
        found(reloaded.cities().findById(CITY.id())), reloaded.cities().existsById(CITY.id())));

    step("2. Create bus " + BUS_ID + " with depot " + CITY.id() + " through BusService");
    busService(reloaded).create(new Bus(BUS_ID, "Demo coach", 50, 1200, CITY.id()));
    reloaded = reopen();
    Optional<Bus> bus = reloaded.buses().findById(BUS_ID);
    results.add(new CaseResult(2, "Bus saved to buses.json", "found, depot " + CITY.id(),
        bus.map(b -> "found, depot " + b.getDepotCityId()).orElse("not found"),
        bus.filter(b -> b.getDepotCityId().equals(CITY.id())).isPresent()));

    step("3. Delete city " + CITY.id() + " while it is the depot of " + BUS_ID);
    Optional<TransportException> refused = attempt(() -> cityService(reopen()).delete(CITY.id()));
    reloaded = reopen();
    boolean kept = reloaded.cities().existsById(CITY.id());
    results.add(new CaseResult(3, "Delete a depot city", "refused, city kept in file",
        refused.map(e -> "refused: " + e.getClass().getSimpleName().replace("Exception", ""))
            .orElse("deleted") + (kept ? ", kept" : ", gone"),
        refused.filter(ValidationException.class::isInstance).isPresent() && kept));

    step("4. Delete " + BUS_ID + ", then " + CITY.id());
    busService(reloaded).delete(BUS_ID);
    cityService(reopen()).delete(CITY.id());
    reloaded = reopen();
    String counts = reloaded.cities().count() + " cities, " + reloaded.buses().count() + " buses";
    results.add(new CaseResult(4, "Files back to the start", cities + " cities, " + buses + " buses",
        counts, reloaded.cities().count() == cities && reloaded.buses().count() == buses));

    step("5. Compare " + dataDir + " with its state before the demo");
    boolean untouched = sameFiles(original, snapshot(dataDir));
    results.add(new CaseResult(5, "Source data unchanged", "byte-for-byte equal",
        untouched ? "byte-for-byte equal" : "changed", untouched));

    return printSummary(results);
  }

  private JsonStorage reopen() {
    JsonStorage storage = JsonStorage.open(workDir);
    out.printf("  reloaded %s: %d cities, %d buses%n", workDir, storage.cities().count(),
        storage.buses().count());
    return storage;
  }

  private static CityService cityService(JsonStorage storage) {
    return new CityService(storage.cities(), storage.routes(), storage.buses(), storage.tariffs());
  }

  private static BusService busService(JsonStorage storage) {
    return new BusService(storage.buses(), storage.cities(), storage.trips(), storage.tickets(),
        storage.luggage());
  }

  private static String found(Optional<City> city) {
    return city.map(c -> "found: " + c.name()).orElse("not found");
  }

  // Відмову повертає як значення, щоб порівняти її з очікуваною
  private Optional<TransportException> attempt(Runnable action) {
    try {
      action.run();
      return Optional.empty();
    } catch (TransportException e) {
      out.println("  REJECTED: " + e.getMessage());
      return Optional.of(e);
    }
  }

  // Попередній запуск міг лишити змінені файли, тому тека щоразу створюється наново
  private void copyData() {
    try {
      if (Files.exists(workDir)) {
        try (Stream<Path> walk = Files.walk(workDir)) {
          for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
            Files.delete(p);
          }
        }
      }
      Files.createDirectories(workDir);
      for (Path file : jsonFiles(dataDir)) {
        Files.copy(file, workDir.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<Path> jsonFiles(Path dir) {
    try (Stream<Path> files = Files.list(dir)) {
      return files.filter(Files::isRegularFile)
          .filter(f -> f.getFileName().toString().endsWith(".json"))
          .sorted()
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Map<String, byte[]> snapshot(Path dir) {
    Map<String, byte[]> files = new TreeMap<>();
    for (Path file : jsonFiles(dir)) {
      try {
        files.put(file.getFileName().toString(), Files.readAllBytes(file));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    return files;
  }

  private static boolean sameFiles(Map<String, byte[]> before, Map<String, byte[]> after) {
    return before.keySet().equals(after.keySet())
        && before.entrySet().stream()
            .allMatch(e -> Arrays.equals(e.getValue(), after.get(e.getKey())));
  }

  private boolean printSummary(List<CaseResult> results) {
    out.println();
    out.println("-- Summary");
    String row = "%-3s %-28s %-30s %-34s %s%n";
    out.printf(row, "#", "Check", "Expected", "Actual", "");
    for (CaseResult r : results) {
      out.printf(row, r.number(), r.title(), r.expected(), r.actual(), r.ok() ? "OK" : "FAIL");
    }
    long passed = results.stream().filter(CaseResult::ok).count();
    out.println("Result: " + passed + "/" + results.size() + " checks OK");
    return passed == results.size();
  }

  private void step(String title) {
    out.println();
    out.println(title);
  }
}
