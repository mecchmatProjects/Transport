# Вимоги §15 у коді

Де в проєкті кожна вимога з розділу 15 умови. Посилання ведуть на файли в `src/`, номери рядків актуальні на 02.12.2026.
Діаграми класів — у [`uml.md`](uml.md).

## Вимоги §15

| Вимога | Де | Що показати |
| --- | --- | --- |
| **Класи та об'єкти** | `model/`: 15 класів і records предметної області | [`Trip`](../src/main/java/transport/model/Trip.java) — рейс як об'єкт зі станом: автобус, час, статус, методи `assignBus`, `reschedule`, `conflictsWith` |
| **Encapsulation** | [`Bus`](../src/main/java/transport/model/Bus.java#L10-L16), [`Ticket`](../src/main/java/transport/model/Ticket.java#L9-L17) | Усі поля `private`, більшість `final`. Статус квитка змінюється лише через `cancel()`/`markUsed()`, які перевіряють перехід. Сервіси повертають копії сутностей ([`AbstractCrudService.copy`](../src/main/java/transport/service/AbstractCrudService.java#L63)), тому сховище не змінити в обхід перевірок |
| | records з перевіркою в компактному конструкторі | [`City`](../src/main/java/transport/model/City.java#L7) не приймає широту поза [-90, 90], [`Route`](../src/main/java/transport/model/Route.java#L13) не приймає порожній маршрут |
| **Inheritance (обґрунтована)** | [`Luggage`](../src/main/java/transport/model/Luggage.java#L6) → `PassengerLuggage`, `Shipment` | Два види багажу з §6 мають спільні вагу, маршрут, статус і життєвий цикл. Клас `sealed`, тож інших видів бути не може |
| | [`AbstractCrudService<T, ID>`](../src/main/java/transport/service/AbstractCrudService.java#L9) → `City/Bus/Route/Tariff/TripService` | Однаковий CRUD; кожен сервіс задає лише свої перевірки (`validate`, `beforeDelete`) |
| | [`InMemoryRepository`](../src/main/java/transport/repository/InMemoryRepository.java#L10) → [`JsonRepository`](../src/main/java/transport/repository/json/JsonRepository.java#L23) | JSON-репозиторій — той самий репозиторій у пам'яті, який після кожної зміни пише файл |
| | `TransportException` → 9 винятків | Див. «Exceptions» нижче |
| **Interfaces** | [`Repository<T, ID>`](../src/main/java/transport/repository/Repository.java#L9) | Сервіси не знають, де лежать дані: у тестах `InMemoryRepository`, у програмі `JsonRepository` |
| | [`TariffPolicy`](../src/main/java/transport/service/tariff/TariffPolicy.java#L9), [`ScheduleOptimizer`](../src/main/java/transport/optimization/ScheduleOptimizer.java#L3), [`CostFunction`](../src/main/java/transport/optimization/CostFunction.java#L3), [`Report`](../src/main/java/transport/reporting/Report.java#L6), [`Transitional`](../src/main/java/transport/model/Transitional.java#L5) | По 2–3 реалізації кожного. В інтерфейсах є `default`-методи (`Repository.getById`, `Report.render`) і `static` (`Transitional.transition`) |
| **Polymorphism** | [`ExperimentRunner`](../src/main/java/transport/optimization/ExperimentRunner.java#L24-L40) | `List<ScheduleOptimizer>` з Greedy і Local Search, обидва запускаються одним циклом |
| | [`FallbackTariffPolicy`](../src/main/java/transport/service/tariff/FallbackTariffPolicy.java#L11) | Тримає дві `TariffPolicy`: спершу таблиця, а якщо пари міст немає — ціна за відстанню. Сервіс квитків не знає, яка з них спрацювала |
| | `Luggage.description()` | Абстрактний [метод](../src/main/java/transport/model/Luggage.java#L37), свій у [`PassengerLuggage`](../src/main/java/transport/model/PassengerLuggage.java#L42) і [`Shipment`](../src/main/java/transport/model/Shipment.java#L50) |
| **Collections** | `List`, `Map`, `Set`, `Optional` скрізь | [`InMemoryRepository`](../src/main/java/transport/repository/InMemoryRepository.java#L14) — `LinkedHashMap` (порядок додавання), [`Schedule`](../src/main/java/transport/optimization/Schedule.java#L24) — `TreeMap` автобус → рейси, `SortedSet` автобусів, `Set<DayOfWeek>` у [`ScheduleTemplate`](../src/main/java/transport/model/ScheduleTemplate.java#L21), незмінні `List.copyOf` у [`ProblemInstance`](../src/main/java/transport/optimization/ProblemInstance.java#L15-L16) |
| **Exceptions** | [`exception/`](../src/main/java/transport/exception): корінь [`TransportException`](../src/main/java/transport/exception/TransportException.java) | 9 власних винятків, серед них абстрактний `CapacityExceededException` для «немає місць» і «немає місця для багажу». `IOException` загортається в `StorageException` ([`JsonCodec`](../src/main/java/transport/repository/json/JsonCodec.java#L148-L150)). Усі ловляться одним `catch` у [`Main`](../src/main/java/transport/cli/Main.java) |
| **Generics** | [`Repository<T, ID>`](../src/main/java/transport/repository/Repository.java#L9), [`LoadResult<T>`](../src/main/java/transport/repository/LoadResult.java), [`AbstractCrudService<T, ID>`](../src/main/java/transport/service/AbstractCrudService.java#L9) | Один репозиторій і один CRUD-сервіс для 8 сутностей з різними типами ключа (`String`, `Integer`, `TariffKey`) |
| | [`Transitional<S extends Enum<S> & Transitional<S>>`](../src/main/java/transport/model/Transitional.java#L5) | Рекурсивне обмеження типу: перевірка переходів одна для `TicketStatus`, `TripStatus`, `LuggageStatus` |
| | [`JsonCodec`](../src/main/java/transport/repository/json/JsonCodec.java#L134-L153) | Узагальнені методи `<T> readFile(Path, TypeReference<T>)`, `writeFile` |
| **Робота з файлами** | [`JsonCodec.writeFile`](../src/main/java/transport/repository/json/JsonCodec.java#L134) | Запис у тимчасовий файл і атомарна заміна (`Files.move` з `ATOMIC_MOVE`), тож файл не лишиться напівзаписаним |
| | [`AppConfig.load`](../src/main/java/transport/config/AppConfig.java#L26), [`ExperimentRunner`](../src/main/java/transport/optimization/ExperimentRunner.java#L73) | Конфігурація тарифів з `data/config.json`; результати експериментів у CSV |
| | [`StorageDemo`](../src/main/java/transport/cli/StorageDemo.java), команда `storage-demo` | Копіює `data/*.json`, змінює дані через сервіси, перечитує файли й порівнює байти вихідних файлів (§20 п.14) |
| **Stream API** | [`SalesReport`](../src/main/java/transport/reporting/SalesReport.java#L41), [`BusReport`](../src/main/java/transport/reporting/BusReport.java#L64-L67) | `groupingBy` для звітів за маршрутами й автобусами |
| | [`GreedyOptimizer`](../src/main/java/transport/optimization/GreedyOptimizer.java#L46), [`Repository.findAll(Predicate)`](../src/main/java/transport/repository/Repository.java) | `toMap`, `filter`, `sorted`, `toList` |
| **`LocalDate`, `LocalTime`, `LocalDateTime`** | [`Trip`](../src/main/java/transport/model/Trip.java#L15-L16) | Дата рейсу `LocalDate` + час відправлення `LocalTime` → `departure()`/`arrival()` як `LocalDateTime` |
| | [`Ticket.soldAt`](../src/main/java/transport/model/Ticket.java#L16), [`TimeWindow`](../src/main/java/transport/model/TimeWindow.java), [`ReportPeriod`](../src/main/java/transport/reporting/ReportPeriod.java) | Час продажу; вікна недоступності автобуса; період звіту |
| | `Duration`, `DayOfWeek`, `Clock` | Час ділянок маршруту, дні курсування шаблону. `Clock` у [`TicketService`](../src/main/java/transport/service/TicketService.java) і [`LuggageService`](../src/main/java/transport/service/LuggageService.java) закриває продаж у момент відправлення; у тестах і демо годинник фіксований |
| | рейс через північ | Граничний випадок 9: тривалість і конфлікти рахуються правильно |
| **Unit testing** | `src/test/java`, кількість — у README, §20 п.15 | JUnit 5 + AssertJ. `@ParameterizedTest` (5 класів), `@TempDir` для файлових тестів (9 класів). Граничні випадки 1–13 ([`edge-cases.md`](edge-cases.md)) і 14–18 (`luggage-demo`) мають тести |
| | CI | GitHub Actions запускає `mvn -B verify` на кожен PR; JaCoCo рахує покриття (`target/site/jacoco/index.html`) |
| **Бізнес-логіка не в `Main`** | [`cli/Main`](../src/main/java/transport/cli/Main.java) | `Main` лише розбирає аргументи й викликає потрібну демо-команду. Уся логіка в `service/`, `optimization/`, `reporting/` |

## Патерни

| Патерн | Де | Навіщо |
| --- | --- | --- |
| Repository | `Repository<T, ID>`, `InMemoryRepository`, `JsonRepository` | Відділити зберігання від бізнес-логіки; в тестах без файлів |
| Template Method | `AbstractCrudService.create/update/delete` + хуки `validate`, `before*` | Спільний сценарій CRUD, перевірки різні |
| Strategy | `TariffPolicy`, `ScheduleOptimizer`, `CostFunction` | Змінити тариф, алгоритм чи цільову функцію без зміни коду, який їх викликає |
| Decorator / ланцюжок | `FallbackTariffPolicy`, `LocalSearchOptimizer(start, …)` | Скласти поведінку з двох реалізацій того самого інтерфейсу |
| Static Factory | `JsonStorage.open`, `RouteSegment.between`, `Route.withUniformDwell`, `CityGraph.fromRoutes`, `Tariff.general` | Іменовані способи створення з перевіркою |
| State machine | `Transitional` + статуси квитка, рейсу, багажу | Недозволений перехід кидає `InvalidStatusTransitionException` |

## Як перевірити

```bash
./mvnw verify          # компіляція, усі тести, покриття
./run.sh storage-demo  # збереження в JSON і повторне читання
```
