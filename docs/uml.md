# UML

Діаграми класів за кодом `main`. Показано поля й основні публічні методи; гетери, `equals`, `toString` і допоміжні класи JSON пропущено.
Узагальнені типи записано як `List~Trip~`, тобто `List<Trip>`. `Repository` і `AbstractCrudService` мають параметри `<T, ID>`.

## 1. Предметна модель (`model`)

Сутності посилаються одна на одну через id (`tripId`, `busId`, `ticketNumber`), а не через об'єкти, щоб їх можна було зберігати в окремих JSON-файлах. Виняток — `Trip`, який тримає сам `Route`.

```mermaid
classDiagram
  direction LR

  class City {
    <<record>>
    String id
    String name
    double latitude
    double longitude
    distanceKmTo(City other) double
  }
  class RouteSegment {
    <<record>>
    City from
    City to
    double distanceKm
    Duration travelTime
    Duration dwellAtEnd
  }
  class Route {
    <<record>>
    int number
    String name
    List~RouteSegment~ segments
    stops() List~City~
    servesDirection(fromCityId, toCityId) boolean
    distanceKm(fromCityId, toCityId) double
    totalDistanceKm() double
    totalDuration() Duration
  }
  class Bus {
    String id
    String model
    int seats
    double luggageCapacityKg
    String depotCityId
    BusStatus status
    List~TimeWindow~ unavailablePeriods
    isAvailableFor(TimeWindow window) boolean
  }
  class Trip {
    String id
    Route route
    LocalDate date
    LocalTime departureTime
    String busId
    TripStatus status
    assignBus(busId)
    unassignBus()
    changeStatus(TripStatus next)
    timeWindow() TimeWindow
    scheduledStops() List~ScheduledStop~
  }
  class ScheduledStop {
    <<record>>
    int stopIndex
    City city
    LocalDateTime arrival
    LocalDateTime departure
  }
  class TimeWindow {
    <<record>>
    LocalDateTime start
    LocalDateTime end
    overlaps(TimeWindow other) boolean
  }
  class ScheduleTemplate {
    <<record>>
    String id
    int routeNumber
    List~LocalTime~ departureTimes
    Set~DayOfWeek~ days
    Duration flex
    int priority
    int expectedPassengers
    double expectedLuggageKg
    tripsOn(LocalDate date, Route route) List~Trip~
  }
  class Passenger {
    <<record>>
    String id
    String fullName
    String phone
  }
  class Ticket {
    String number
    String tripId
    Passenger passenger
    String fromCityId
    String toCityId
    int seatNumber
    BigDecimal price
    LocalDateTime soldAt
    TicketStatus status
    cancel()
    markUsed()
  }
  class Luggage {
    <<abstract>>
    String id
    String tripId
    String fromCityId
    String toCityId
    double weightKg
    double volumeM3
    BigDecimal price
    LuggageStatus status
    load()
    depart()
    arrive()
    deliver()
    cancel()
  }
  class PassengerLuggage {
    String ticketNumber
  }
  class Shipment {
    Contact sender
    Contact recipient
  }
  class Contact {
    <<record>>
    String fullName
    String phone
  }
  class Tariff {
    <<record>>
    String fromCityId
    String toCityId
    Integer routeNumber
    BigDecimal fare
    BigDecimal luggageRatePerKg
    luggagePrice(double weightKg) BigDecimal
  }

  class BusStatus {
    <<enumeration>>
    AVAILABLE
    IN_SERVICE
    MAINTENANCE
    UNAVAILABLE
  }
  class TripStatus {
    <<enumeration>>
    SCHEDULED
    IN_PROGRESS
    COMPLETED
    CANCELLED
  }
  class TicketStatus {
    <<enumeration>>
    SOLD
    CANCELLED
    USED
  }
  class LuggageStatus {
    <<enumeration>>
    REGISTERED
    LOADED
    IN_TRANSIT
    ARRIVED
    DELIVERED
    CANCELLED
  }
  class Transitional {
    <<interface>>
    canTransitionTo(next) boolean
  }

  Route "1" *-- "1..*" RouteSegment
  RouteSegment --> "2" City : from, to
  Trip --> "1" Route
  Trip ..> Bus : busId
  Trip --> TripStatus
  Trip ..> ScheduledStop : creates
  Bus --> BusStatus
  Bus --> "*" TimeWindow : unavailablePeriods
  Bus ..> City : depotCityId
  ScheduleTemplate ..> Route : routeNumber
  ScheduleTemplate ..> Trip : creates
  Ticket ..> Trip : tripId
  Ticket *-- Passenger
  Ticket --> TicketStatus
  Luggage <|-- PassengerLuggage
  Luggage <|-- Shipment
  Luggage ..> Trip : tripId
  Luggage --> LuggageStatus
  PassengerLuggage ..> Ticket : ticketNumber
  Shipment *-- "2" Contact
  Tariff ..> City : fromCityId, toCityId
  Tariff ..> Route : routeNumber
  Transitional <|.. TripStatus
  Transitional <|.. TicketStatus
  Transitional <|.. LuggageStatus
```

## 2. Сервіси, сховище, тарифи (`service`, `repository`)

```mermaid
classDiagram
  direction TB

  class Repository {
    <<interface>>
    findById(id) Optional
    getById(id) T
    findAll() List
    findAll(filter) List
    add(entity) T
    save(entity) T
    deleteById(id) boolean
    count() long
  }
  class InMemoryRepository
  class JsonRepository {
    loadResult() LoadResult
    flush()
  }
  class JsonStorage {
    open(Path dataDir)$ JsonStorage
    openSkippingInvalid(Path dataDir)$ JsonStorage
    loadErrors() List~LoadError~
  }
  Repository <|.. InMemoryRepository
  InMemoryRepository <|-- JsonRepository
  JsonStorage *-- "8" JsonRepository : cities, buses, routes, ...

  class AbstractCrudService {
    <<abstract>>
    create(entity) T
    update(entity) T
    get(id) T
    list() List
    delete(id)
    #validate(entity)*
    #beforeCreate(entity)
    #beforeUpdate(existing, updated)
    #beforeDelete(entity)
  }
  class CityService
  class BusService {
    available(TimeWindow window) List~Bus~
    activeTripsOf(busId) List~Trip~
  }
  class RouteService {
    findRoutesBetween(fromCityId, toCityId) List~Route~
  }
  class TripService {
    assignBus(tripId, busId) Trip
    unassignBus(tripId) Trip
    start(tripId) Trip
    complete(tripId) Trip
    cancel(tripId) Trip
    findByDate(LocalDate date) List~Trip~
  }
  class TariffService
  AbstractCrudService <|-- CityService
  AbstractCrudService <|-- BusService
  AbstractCrudService <|-- RouteService
  AbstractCrudService <|-- TripService
  AbstractCrudService <|-- TariffService
  AbstractCrudService --> Repository

  class TripLoad {
    requireFits(Trip trip, Bus bus)
  }
  TripService --> TripLoad
  BusService --> TripLoad

  class TicketService {
    sell(tripId, passenger, fromCityId, toCityId) Ticket
    sell(tripId, passenger, fromCityId, toCityId, seat) Ticket
    cancel(ticketNumber) Ticket
    markUsed(ticketNumber) Ticket
    availableSeats(tripId, fromCityId, toCityId) int
    passengersBySegment(tripId) List~Integer~
  }
  class LuggageService {
    registerPassengerLuggage(ticketNumber, weightKg, volumeM3) PassengerLuggage
    registerShipment(tripId, from, to, weightKg, volumeM3, sender, recipient) Shipment
    load(id) Luggage
    depart(id) Luggage
    arrive(id) Luggage
    deliver(id) Luggage
    cancel(id) Luggage
    availableKg(tripId, fromCityId, toCityId) double
  }
  class ScheduleService {
    problemFor(LocalDate date) ProblemInstance
    schedule(LocalDate date) OptimizationResult
  }
  TicketService --> Repository
  TicketService --> LuggageService : cancel скасовує багаж квитка
  LuggageService --> Repository
  ScheduleService --> TripService
  ScheduleService --> ScheduleOptimizer

  class TariffPolicy {
    <<interface>>
    ticketPrice(route, fromCityId, toCityId) Optional~BigDecimal~
    luggagePrice(route, fromCityId, toCityId, kg) Optional~BigDecimal~
  }
  class TableTariffPolicy
  class DistanceTariffPolicy
  class FallbackTariffPolicy
  TariffPolicy <|.. TableTariffPolicy
  TariffPolicy <|.. DistanceTariffPolicy
  TariffPolicy <|.. FallbackTariffPolicy
  FallbackTariffPolicy --> "2" TariffPolicy : primary, fallback
  TicketService --> TariffPolicy
  LuggageService --> TariffPolicy

  class ScheduleOptimizer {
    <<interface>>
  }
```

## 3. Оптимізація розкладу (`optimization`)

`optimization` не залежить від `service` і `repository`: оптимізатор отримує готовий `ProblemInstance`.

```mermaid
classDiagram
  direction LR

  class ScheduleOptimizer {
    <<interface>>
    optimize(ProblemInstance problem) OptimizationResult
    name() String
  }
  class GreedyOptimizer
  class LocalSearchOptimizer {
    ScheduleOptimizer start
    int maxPasses
  }
  ScheduleOptimizer <|.. GreedyOptimizer
  ScheduleOptimizer <|.. LocalSearchOptimizer
  LocalSearchOptimizer --> ScheduleOptimizer : start

  class CostFunction {
    <<interface>>
    evaluate(Schedule schedule, ProblemInstance problem) double
  }
  class WeightedCostFunction
  CostFunction <|.. WeightedCostFunction
  GreedyOptimizer --> CostFunction
  LocalSearchOptimizer --> CostFunction

  class ProblemInstance {
    <<record>>
    CityGraph graph
    List~Bus~ buses
    List~TripDemand~ demands
    ScheduleConstraints constraints
  }
  class TripDemand {
    <<record>>
    String id
    Route route
    LocalDateTime preferredDeparture
    Duration flex
    int priority
    int expectedPassengers
    double expectedLuggageKg
  }
  class ScheduleConstraints {
    <<record>>
    Duration minTurnaround
    Duration maxDailyWork
    double avgSpeedKmh
  }
  class CityGraph {
    fromRoutes(routes)$ CityGraph
    shortestDistanceKm(from, to) double
    deadheadMinutes(from, to, speedKmh) int
  }
  ProblemInstance *-- CityGraph
  ProblemInstance *-- "*" TripDemand
  ProblemInstance *-- ScheduleConstraints

  class Schedule {
    assign(Assignment a)
    unassign(demandId) Optional~Assignment~
    assignmentsOf(busId) List~Assignment~
    usedBusIds() SortedSet~String~
    unassignedDemandIds() Set~String~
    copy() Schedule
  }
  class Assignment {
    <<record>>
    String demandId
    String busId
    LocalDateTime departure
  }
  Schedule o-- "*" Assignment

  class OptimizationResult {
    <<record>>
    Schedule schedule
    double cost
    Duration runtime
    ScheduleMetrics metrics
  }
  class ScheduleMetrics {
    <<record>>
    int busesUsed
    double totalDistanceKm
    double deadheadKm
    long idleMinutes
    double avgLoadFactor
    int conflicts
    int unassigned
  }
  OptimizationResult *-- Schedule
  OptimizationResult *-- ScheduleMetrics

  class ConflictChecker {
    check(Schedule schedule, ProblemInstance problem) List~Conflict~
    canAssign(Schedule schedule, Assignment candidate, ProblemInstance problem) boolean
  }
  class Conflict {
    <<record>>
    ConflictType type
    String busId
    String description
  }
  class ConflictType {
    <<enumeration>>
    OVERLAP
    TURNAROUND
    WRONG_LOCATION
    CAPACITY
    TIME_WINDOW
    BUS_UNAVAILABLE
    WORKING_HOURS
  }
  ConflictChecker ..> Conflict : creates
  Conflict --> ConflictType
  GreedyOptimizer --> ConflictChecker
  LocalSearchOptimizer --> ConflictChecker

  class LowerBound {
    minBuses(ProblemInstance problem)$ int
  }
  class InstanceGenerator {
    generate(ExperimentSize size) ProblemInstance
    generateWithReference(ExperimentSize size) Generated
  }
  class ExperimentRunner
  ExperimentRunner --> InstanceGenerator
  ExperimentRunner --> ScheduleOptimizer
  ExperimentRunner --> LowerBound
```

## 4. Винятки і звіти (`exception`, `reporting`)

```mermaid
classDiagram
  direction TB

  class RuntimeException
  class TransportException
  class CapacityExceededException {
    <<abstract>>
  }
  RuntimeException <|-- TransportException
  TransportException <|-- ValidationException
  TransportException <|-- EntityNotFoundException
  TransportException <|-- DuplicateEntityException
  TransportException <|-- InvalidStatusTransitionException
  TransportException <|-- ScheduleConflictException
  TransportException <|-- StorageException
  TransportException <|-- CapacityExceededException
  CapacityExceededException <|-- NoSeatsAvailableException
  CapacityExceededException <|-- LuggageCapacityExceededException

  class Report {
    <<interface>>
    title() String
    columns() List~String~
    rows() List~List~
  }
  class ReportPeriod {
    <<record>>
    LocalDate from
    LocalDate to
    all()$ ReportPeriod
    day(LocalDate date)$ ReportPeriod
    contains(LocalDate date) boolean
  }
  Report <|.. SalesReport
  Report <|.. LuggageReport
  Report <|.. BusReport
  SalesReport --> ReportPeriod
  LuggageReport --> ReportPeriod
  BusReport --> ReportPeriod
  class TextTable {
    render(title, columns, rows)$ String
  }
```

## 5. Залежності пакетів

Стрілка означає «імпортує»; діаграма зібрана з `import` у коді. Пакет `exception` імпортують усі, крім `optimization` і `util`, тому його стрілки не показано.

```mermaid
flowchart TB
  cli --> service
  cli --> reporting
  cli --> optimization
  cli --> repository
  cli --> config
  service --> optimization
  service --> repository
  service --> config
  config --> repository
  reporting --> repository
  repository --> model
  reporting --> model
  service --> model
  optimization --> model
  model --> util
```

## 6. Статуси квитка, рейсу й багажу

Переходи перевіряє `Transitional.transition`: недозволений, наприклад повторне скасування, кидає `InvalidStatusTransitionException`.

```mermaid
stateDiagram-v2
  direction LR
  state "Квиток (TicketStatus)" as T {
    [*] --> SOLD
    SOLD --> CANCELLED : cancel
    SOLD --> USED : markUsed
  }
```

```mermaid
stateDiagram-v2
  direction LR
  state "Рейс (TripStatus)" as R {
    [*] --> SCHEDULED
    SCHEDULED --> IN_PROGRESS : start
    SCHEDULED --> CANCELLED : cancel
    IN_PROGRESS --> COMPLETED : complete
  }
```

```mermaid
stateDiagram-v2
  direction LR
  state "Багаж (LuggageStatus)" as L {
    [*] --> REGISTERED
    REGISTERED --> LOADED : load
    REGISTERED --> CANCELLED : cancel
    LOADED --> IN_TRANSIT : depart
    LOADED --> CANCELLED : cancel
    IN_TRANSIT --> ARRIVED : arrive
    ARRIVED --> DELIVERED : deliver
  }
```

Скасований квиток і багаж місця не займають. Використаний квиток і прибулий багаж займають, бо рейс ще може бути `SCHEDULED`.

## 7. Завантаження JSON (`repository.json`)

```mermaid
classDiagram
  direction LR

  class JsonStorage {
    <<final>>
    -Path dataDir
    open(Path dataDir)$ JsonStorage
    openSkippingInvalid(Path dataDir)$ JsonStorage
    loadErrors() List~LoadError~
    flushAll()
  }
  class JsonRepository {
    <<final>>
    -Path file
    -LoadResult loadResult
    save(entity) T
    deleteById(id) boolean
    flush()
  }
  class JsonCodec {
    <<final>>
    -ObjectMapper mapper
    withCities(Collection catalogue) JsonCodec
    withRoutes(Collection catalogue) JsonCodec
    readFile(Path file, TypeReference type) T
    writeFile(Path file, T value, TypeReference type)
  }
  class LoadResult {
    <<record>>
    List~T~ items
    List~LoadError~ errors
  }
  class LoadError {
    <<record>>
    String file
    int record
    String message
  }
  class TariffKey {
    <<record>>
    String fromCityId
    String toCityId
    Integer routeNumber
  }

  JsonStorage *-- "8" JsonRepository
  JsonStorage ..> JsonCodec : creates
  JsonRepository --> JsonCodec
  JsonRepository --> LoadResult
  LoadResult *-- "0..*" LoadError
  JsonStorage ..> TariffKey : id of Tariff
```

| Що | Як |
| --- | --- |
| Порядок читання | міста → маршрути → рейси, далі автобуси, тарифи, шаблони, квитки, багаж. `JsonCodec.withCities` і `withRoutes` дають кодеку каталог, тож маршрут посилається на місто за id, а рейс на маршрут за номером |
| Поганий запис | `openSkippingInvalid` відкидає його й кладе в `LoadResult.errors()` з файлом і номером запису (граничні випадки 1–3); `open` кидає `StorageException` |
| Запис | `JsonRepository.save` і `deleteById` одразу пишуть файл через тимчасовий файл і атомарну заміну; якщо запис не вдався, пам'ять відкочується до стану файлу |

## 8. Точка входу (`cli`)

```mermaid
classDiagram
  class Main {
    <<final>>
    main(String[] args)$
  }
  class CaseResult {
    <<record>>
    int number
    String title
    String expected
    String actual
    boolean ok
  }
  class DemoScenario
  class TicketDemo
  class LuggageDemo
  class ReportsDemo
  class OptimizeDemo
  class StorageDemo

  Main ..> DemoScenario : demo
  Main ..> TicketDemo : tickets-demo
  Main ..> LuggageDemo : luggage-demo
  Main ..> ReportsDemo : reports
  Main ..> OptimizeDemo : optimize
  Main ..> StorageDemo : storage-demo
  DemoScenario ..> CaseResult
  LuggageDemo ..> CaseResult
  StorageDemo ..> CaseResult
  StorageDemo ..> JsonStorage
```

Кожна команда CLI — окремий клас; `Main` лише розбирає аргументи, бізнес-логіки в ньому немає (§15).
