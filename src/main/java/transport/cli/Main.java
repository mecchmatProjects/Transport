package transport.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import transport.exception.TransportException;
import transport.exception.ValidationException;
import transport.repository.LoadError;
import transport.repository.json.JsonStorage;
import transport.reporting.ReportPeriod;

/** Точка входу: перевірка даних і демо-сценарії зрізів. */
public final class Main {

  private static final Path DEFAULT_DATA = Path.of("data");

  private Main() {}

  public static void main(String[] args) {
    PrintStream out = System.out;
    String command = args.length > 0 ? args[0] : "help";
    Path dataDir = args.length > 1 ? Path.of(args[1]) : DEFAULT_DATA;
    try {
      switch (command) {
        case "check" -> check(dataDir, out);
        case "tickets-demo" -> new TicketDemo(dataDir, out).run();
        case "demo" -> {
          if (!new DemoScenario(dataDir, out).run()) {
            System.exit(1);
          }
        }
        case "luggage-demo" -> {
          if (!new LuggageDemo(dataDir, out).run()) {
            System.exit(1);
          }
        }
        case "reports" -> new ReportsDemo(dataDir, out, period(args)).run();
        case "optimize" -> new OptimizeDemo(dataDir, out, date(args)).run();
        case "storage-demo" -> {
          if (!new StorageDemo(dataDir, out).run()) {
            System.exit(1);
          }
        }
        default -> usage(out);
      }
    } catch (TransportException e) {
      out.println("Error: " + e.getMessage());
      System.exit(1);
    }
  }

  // Граничні випадки 1–3: некоректні записи відкидаються, решта даних завантажується
  static JsonStorage check(Path dataDir, PrintStream out) {
    JsonStorage storage = JsonStorage.openSkippingInvalid(dataDir);
    out.printf("Loaded from %s: %d cities, %d routes, %d buses, %d tariffs, %d trips,"
            + " %d tickets, %d luggage%n",
        dataDir, storage.cities().count(), storage.routes().count(), storage.buses().count(),
        storage.tariffs().count(), storage.trips().count(), storage.tickets().count(),
        storage.luggage().count());
    List<LoadError> errors = storage.loadErrors();
    if (errors.isEmpty()) {
      out.println("No invalid records.");
      return storage;
    }
    out.println("Skipped " + errors.size() + " invalid record(s):");
    errors.forEach(e -> out.println("  " + e));
    return storage;
  }

  // reports [dataDir] [from [to]]: без дат усі рейси, з однією датою один день
  static ReportPeriod period(String[] args) {
    try {
      if (args.length <= 2) {
        return ReportPeriod.all();
      }
      LocalDate from = LocalDate.parse(args[2]);
      return new ReportPeriod(from, args.length > 3 ? LocalDate.parse(args[3]) : from);
    } catch (DateTimeParseException e) {
      throw new ValidationException("date must look like 2026-12-01: " + e.getParsedString());
    }
  }

  // optimize [dataDir] [date]: без дати сьогоднішній день
  static LocalDate date(String[] args) {
    if (args.length <= 2) {
      return LocalDate.now();
    }
    try {
      return LocalDate.parse(args[2]);
    } catch (DateTimeParseException e) {
      throw new ValidationException("date must look like 2026-12-01: " + e.getParsedString());
    }
  }

  private static void usage(PrintStream out) {
    out.println("Usage:");
    out.println("  check [dataDir]          load data and list invalid records");
    out.println("  tickets-demo [dataDir]   sell and cancel tickets on a demo trip");
    out.println("  demo [dataDir]           slice 1: edge cases 1-8 with a summary table");
    out.println("  luggage-demo [dataDir]   register and cancel luggage, cases 14-18 with a table");
    out.println("  reports [dataDir] [from [to]]  sales, luggage and bus reports by trip date");
    out.println("  optimize [dataDir] [date]      Greedy vs Local Search, schedule with buses");
    out.println("  storage-demo [dataDir]         save changes to a copy in target/ and read them back");
  }
}
