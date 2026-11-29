package transport.model;

/** Статус квитка (README §4): {@code SOLD -> CANCELLED | USED}. */
public enum TicketStatus implements Transitional<TicketStatus> {
  SOLD,
  CANCELLED,
  USED;

  @Override
  public boolean canTransitionTo(TicketStatus next) {
    return this == SOLD && (next == CANCELLED || next == USED);
  }

  // Рейс лишається SCHEDULED, тож використаний квиток місце не звільняє, як і прибулий багаж
  public boolean occupiesSeat() {
    return this != CANCELLED;
  }
}
