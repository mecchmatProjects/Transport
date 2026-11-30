package transport.reporting;

import java.util.List;

/** Звіт-таблиця: назва, колонки й рядки; останній рядок може бути підсумком. */
public interface Report {

  /** Назва звіту разом із періодом. */
  String title();

  /** Назви колонок. */
  List<String> columns();

  /** Рядки таблиці, у кожному стільки комірок, скільки колонок. */
  List<List<String>> rows();

  /** Таблиця як текст для консолі. */
  default String render() {
    return TextTable.render(title(), columns(), rows());
  }
}
