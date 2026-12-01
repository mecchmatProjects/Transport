package transport.optimization;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ExperimentRunnerTest {

  private static final List<ExperimentSize> SIZES = List.of(ExperimentSize.S1, ExperimentSize.S2);
  private static final int SEEDS = 3;

  private static String[] cells(String line) {
    return line.split(",");
  }

  private static int column(String name) {
    return List.of(cells(ExperimentRunner.HEADER)).indexOf(name);
  }

  // рядки без часу виконання, він залежить від машини
  private static List<String> withoutRuntime(List<String> lines) {
    int runtime = column("runtime_ms");
    return lines.stream()
        .map(
            line -> {
              String[] c = cells(line);
              c[runtime] = "";
              return String.join(",", c);
            })
        .toList();
  }

  @Test
  void everySizeSeedAndOptimizerGetsARow() {
    List<String> lines = ExperimentRunner.run(SIZES, SEEDS);

    assertThat(lines.get(0)).isEqualTo(ExperimentRunner.HEADER);
    assertThat(lines).hasSize(1 + SIZES.size() * SEEDS * 3);
    assertThat(lines.subList(1, 4))
        .extracting(line -> cells(line)[column("optimizer")])
        .containsExactly("Reference", "Greedy", "LocalSearch");
    assertThat(lines.subList(1, lines.size()))
        .allMatch(line -> cells(line).length == cells(lines.get(0)).length);
  }

  @Test
  void schedulesHaveNoConflictsAndReferenceCoversEverything() {
    List<String> lines = ExperimentRunner.run(SIZES, SEEDS);

    for (String line : lines.subList(1, lines.size())) {
      String[] c = cells(line);
      assertThat(c[column("conflicts")]).isEqualTo("0");
      if (c[column("optimizer")].equals("Reference")) {
        assertThat(c[column("unassigned")]).isEqualTo("0");
        assertThat(Integer.parseInt(c[column("lower_bound")]))
            .isLessThanOrEqualTo(Integer.parseInt(c[column("buses_used")]));
      }
    }
  }

  @Test
  void localSearchIsNotWorseThanGreedy() {
    List<String> lines = ExperimentRunner.run(SIZES, SEEDS);
    int optimizer = column("optimizer");
    int cost = column("cost");

    for (int i = 1; i < lines.size(); i += 3) {
      String[] greedy = cells(lines.get(i + 1));
      String[] search = cells(lines.get(i + 2));
      assertThat(greedy[optimizer]).isEqualTo("Greedy");
      assertThat(search[optimizer]).isEqualTo("LocalSearch");
      assertThat(Double.parseDouble(search[cost]))
          .isLessThanOrEqualTo(Double.parseDouble(greedy[cost]));
    }
  }

  @Test
  void sameSeedsGiveSameRows() {
    assertThat(withoutRuntime(ExperimentRunner.run(SIZES, 2)))
        .isEqualTo(withoutRuntime(ExperimentRunner.run(SIZES, 2)));
  }
}
