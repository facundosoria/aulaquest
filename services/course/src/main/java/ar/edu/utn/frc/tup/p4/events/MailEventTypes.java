package ar.edu.utn.frc.tup.p4.events;

/** Event type names consumed from the Notifications service. */
public final class MailEventTypes {

    /** Event with which Notifications reports what happened to a mail. */
    public static final String MAIL_DELIVERY_RESULT = "MAIL_DELIVERY_RESULT";

    /** Version of the mail delivery result contract. */
    public static final int MAIL_DELIVERY_RESULT_VERSION = 1;

    /** Canonical producer identifier for the notifications microservice. */
    public static final String EVENT_PRODUCER = "tema-11-social-notifications";

    private MailEventTypes() {
    }
}
