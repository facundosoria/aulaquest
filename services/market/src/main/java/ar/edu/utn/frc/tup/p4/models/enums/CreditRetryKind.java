package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Credit command of an order that Mercado resends after Accounting answers
 * {@code TECHNICAL_FAILURE} (tpi-market#427). Each kind names the event type
 * of the command it resends, so the original outbox row can be found.
 */
public enum CreditRetryKind {

    /**
     * Lives of a confirmed purchase, credited by
     * {@code LIFE_PURCHASE_CONFIRMED}.
     */
    LIFE("LIFE_PURCHASE_CONFIRMED"),

    /**
     * Item of a purchase still waiting for its credit, credited by
     * {@code ITEM_CONFIRMED}.
     */
    ITEM("ITEM_CONFIRMED");

    /** Event type of the credit command this kind resends. */
    private final String commandEventType;

    /**
     * Builds a kind.
     *
     * @param eventType event type of the credit command
     */
    CreditRetryKind(String eventType) {
        this.commandEventType = eventType;
    }

    /**
     * Event type of the credit command this kind resends.
     *
     * @return the event type, in {@code SCREAMING_SNAKE_CASE}
     */
    public String eventType() {
        return commandEventType;
    }
}
