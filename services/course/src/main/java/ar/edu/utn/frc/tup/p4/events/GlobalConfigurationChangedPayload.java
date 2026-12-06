package ar.edu.utn.frc.tup.p4.events;

/** Payload emitted by Backoffice when a global parameter changes. */
public record GlobalConfigurationChangedPayload(
        String paramKey,
        String parameterType,
        Object value,
        Integer version) {
}
