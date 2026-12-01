package transport.optimization;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Прогін Greedy і Local Search на згенерованих задачах S1-S4, результат у CSV. */
public final class ExperimentRunner {

  static final String HEADER =
      "size,cities,routes,buses,trips,optimizer,seed,runtime_ms,buses_used,total_km,deadhead_km,"
          + "avg_load,idle_min,conflicts,unassigned,cost,lower_bound";
  static final int LOCAL_SEARCH_PASSES = 20;

  private ExperimentRunner() {}

  /** Рядок CSV на кожну пару розмір, seed і алгоритм, плюс Reference із запланованим розкладом. */
  public static List<String> run(List<ExperimentSize> sizes, int seeds) {
    CostFunction cost = new WeightedCostFunction();
    GreedyOptimizer greedy = new GreedyOptimizer(cost);
    List<ScheduleOptimizer> optimizers =
        List.of(greedy, new LocalSearchOptimizer(greedy, cost, LOCAL_SEARCH_PASSES));
    List<String> lines = new ArrayList<>();
    lines.add(HEADER);
    for (ExperimentSize size : sizes) {
      for (long seed = 1; seed <= seeds; seed++) {
        InstanceGenerator.Generated generated =
            new InstanceGenerator(seed).generateWithReference(size);
        ProblemInstance problem = generated.problem();
        int lowerBound = LowerBound.minBuses(problem);
        Schedule reference = generated.reference();
        lines.add(
            row(
                size, "Reference", seed, 0,
                ScheduleMetrics.of(reference, problem),
                cost.evaluate(reference, problem), lowerBound));
        for (ScheduleOptimizer optimizer : optimizers) {
          OptimizationResult result = optimizer.optimize(problem);
          lines.add(
              row(
                  size, optimizer.name(), seed, result.runtime().toMillis(),
                  result.metrics(), result.cost(), lowerBound));
        }
      }
    }
    return lines;
  }

  private static String row(
      ExperimentSize size,
      String optimizer,
      long seed,
      long runtimeMs,
      ScheduleMetrics m,
      double cost,
      int lowerBound) {
    return String.format(
        Locale.ROOT,
        "%s,%d,%d,%d,%d,%s,%d,%d,%d,%.2f,%.2f,%.3f,%d,%d,%d,%.2f,%d",
        size.name(), size.cities(), size.routes(), size.buses(), size.trips(), optimizer, seed,
        runtimeMs, m.busesUsed(), m.totalDistanceKm(), m.deadheadKm(), m.avgLoadFactor(),
        m.idleMinutes(), m.conflicts(), m.unassigned(), cost, lowerBound);
  }

  /** Аргументи: кількість seed (5 за замовчуванням) і файл для CSV (інакше в консоль). */
  public static void main(String[] args) throws IOException {
    int seeds = args.length > 0 ? Integer.parseInt(args[0]) : 5;
    List<String> lines = run(ExperimentSize.ALL, seeds);
    if (args.length > 1) {
      Files.write(Path.of(args[1]), lines);
    } else {
      lines.forEach(System.out::println);
    }
  }
}
