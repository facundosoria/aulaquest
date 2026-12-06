package ar.edu.utn.frc.tup.p4.events;

/** Event names consumed from administration.events. */
@SuppressWarnings("PMD.CommentRequired")
public final class AdministrationEventTypes {

    public static final String GLOBAL_CONFIGURATION_CHANGED = "GLOBAL_CONFIGURATION_CHANGED";
    public static final int GLOBAL_CONFIGURATION_CHANGED_VERSION = 1;

    public static final String PARAMETER_DEFINITION_CREATED = "PARAMETER_DEFINITION_CREATED";
    public static final int PARAMETER_DEFINITION_CREATED_VERSION = 1;

    private AdministrationEventTypes() {
    }
}
