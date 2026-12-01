package transport.reporting;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

/** Текстова таблиця для консолі: перша колонка ліворуч, решта (числа) праворуч. */
public final class TextTable {

  private TextTable() {}

  public static String render(String title, List<String> columns, List<List<String>> rows) {
    int[] width = new int[columns.size()];
    measure(width, columns);
    for (List<String> row : rows) {
      if (row.size() != columns.size()) {
        throw new IllegalArgumentException(
            "row has " + row.size() + " cells, expected " + columns.size() + ": " + row);
      }
      measure(width, row);
    }
    StringBuilder text = new StringBuilder("== ").append(title).append(" ==\n");
    line(text, width, columns);
    StringBuilder rule = new StringBuilder();
    for (int i = 0; i < width.length; i++) {
      rule.append(i == 0 ? "" : "  ").append("-".repeat(width[i]));
    }
    text.append(rule).append('\n');
    rows.forEach(row -> line(text, width, row));
    return text.toString();
  }

  static String money(BigDecimal amount) {
    return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
  }

  static String kg(double kg) {
    return String.format(Locale.ROOT, "%.1f", kg);
  }

  private static void measure(int[] width, List<String> cells) {
    for (int i = 0; i < width.length; i++) {
      width[i] = Math.max(width[i], cells.get(i).length());
    }
  }

  private static void line(StringBuilder text, int[] width, List<String> cells) {
    StringBuilder line = new StringBuilder();
    for (int i = 0; i < width.length; i++) {
      String format = i == 0 ? "%-" + width[i] + "s" : "  %" + width[i] + "s";
      line.append(String.format(format, cells.get(i)));
    }
    text.append(line.toString().stripTrailing()).append('\n');
  }
}
