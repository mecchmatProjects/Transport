package transport.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static transport.service.ServiceFixture.DATE;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import transport.exception.ValidationException;
import transport.model.Contact;
import transport.model.Passenger;
import transport.model.Route;
import transport.service.tariff.TariffPolicy;

// Рейс T1 відправляється 23.09 о 08:00; продаж закривається в момент відправлення
class DepartedTripSalesTest {

  private static final LocalDateTime DEPARTURE = DATE.atTime(8, 0);
  private static final Passenger IVAN = new Passenger("P1", "Ivan Petrenko", null);
  private static final Contact CONTACT = new Contact("Olena Shevchuk", null);

  private final ServiceFixture f = new ServiceFixture();

  @BeforeEach
  void setUp() {
    f.tripService.create(f.trip("T1", LocalTime.of(8, 0)));
    f.tripService.assignBus("T1", "AA1234");
  }

  @Test
  void ticketIsSoldUntilAMinuteBeforeDeparture() {
    Services early = at(DEPARTURE.minusMinutes(1));
    assertThat(early.tickets.sell("T1", IVAN, "KYIV", "RIVNE").getNumber()).isEqualTo("T1-001");

    Services late = at(DEPARTURE);
    assertThatThrownBy(() -> late.tickets.sell("T1", IVAN, "KYIV", "RIVNE"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("departed");
    assertThatThrownBy(() -> late.tickets.sell("T1", IVAN, "KYIV", "RIVNE", 5))
        .isInstanceOf(ValidationException.class);
    assertThat(f.tickets.count()).isEqualTo(1);
  }

  @Test
  void ticketToALaterStopIsAlsoClosedAfterDeparture() {
    Services late = at(DEPARTURE.plusHours(2));

    assertThatThrownBy(() -> late.tickets.sell("T1", IVAN, "RIVNE", "LUTSK"))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("departed");
  }

  @Test
  void passengerLuggageFollowsTheSameRule() {
    String ticket = at(DEPARTURE.minusDays(1)).tickets.sell("T1", IVAN, "KYIV", "RIVNE")
        .getNumber();

    at(DEPARTURE.minusMinutes(1)).luggage.registerPassengerLuggage(ticket, 10, 0.1);
    assertThatThrownBy(() -> at(DEPARTURE).luggage.registerPassengerLuggage(ticket, 10, 0.1))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("departed");
    assertThat(f.luggage.count()).isEqualTo(1);
  }

  @Test
  void shipmentFollowsTheSameRule() {
    at(DEPARTURE.minusMinutes(1)).luggage
        .registerShipment("T1", "KYIV", "LUTSK", 10, 0.1, CONTACT, CONTACT);

    assertThatThrownBy(() -> at(DEPARTURE).luggage
        .registerShipment("T1", "KYIV", "LUTSK", 10, 0.1, CONTACT, CONTACT))
        .isInstanceOf(ValidationException.class)
        .hasMessageContaining("departed");
    assertThat(f.luggage.count()).isEqualTo(1);
  }

  @Test
  void cancelStaysPossibleAfterDeparture() {
    String ticket = at(DEPARTURE.minusDays(1)).tickets.sell("T1", IVAN, "KYIV", "RIVNE")
        .getNumber();

    assertThat(at(DEPARTURE.plusHours(1)).tickets.cancel(ticket).isActive()).isFalse();
  }

  private Services at(LocalDateTime now) {
    Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    TariffPolicy pricing = new FlatPrice();
    LuggageService luggage =
        new LuggageService(f.luggage, f.tickets, f.trips, f.buses, pricing, clock);
    return new Services(
        new TicketService(f.tickets, f.trips, f.buses, pricing, luggage, clock), luggage);
  }

  private record Services(TicketService tickets, LuggageService luggage) {}

  private static final class FlatPrice implements TariffPolicy {

    @Override
    public Optional<BigDecimal> ticketPrice(Route route, String fromCityId, String toCityId) {
      return Optional.of(BigDecimal.TEN);
    }

    @Override
    public Optional<BigDecimal> luggagePrice(
        Route route, String fromCityId, String toCityId, double kg) {
      return Optional.of(BigDecimal.ONE);
    }
  }
}
