package ar.edu.utn.frc.tup.p4.events;

/** Event type names consumed from the Users and Identity service. */
public final class UserEventTypes {

    /** Event emitted when a student activates the email used to register. */
    public static final String STUDENT_REGISTERED = "STUDENT_REGISTERED";

    /** Version of the student registration event contract. */
    public static final int STUDENT_REGISTERED_VERSION = 1;

    /** Event with which users answers how it classified each email of a batch. */
    public static final String COHORT_INVITATIONS_CLASSIFIED = "COHORT_INVITATIONS_CLASSIFIED";

    /** Event with which users reports a step of a student's invitation. */
    public static final String COHORT_INVITATION_PROGRESS = "COHORT_INVITATION_PROGRESS";

    /** Version of the invitation events contract. */
    public static final int COHORT_INVITATION_EVENTS_VERSION = 1;

    /** Canonical producer identifier for the users microservice. */
    public static final String EVENT_PRODUCER = "tema-01-users-service";

    private UserEventTypes() {
    }
}
