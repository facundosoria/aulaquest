package com.utn.tpi.roadmap.events;

import java.util.Set;
import java.util.UUID;

/** Resolves organization context for Kafka events. */
public final class OrganizationEventPolicy {

    /**
     * Platform-wide events without organization: the global PAR
     * refresh and the engine parameter catalog.
     */
    private static final Set<String> GLOBAL_EVENT_TYPES =
            Set.of("GLOBAL_CONFIGURATION_CHANGED", "PARAMETER_CATALOG_DECLARED",
                    "PARAMETER_DEFINITION_CREATED");

    /** Event types this service consumes; unknown ones are ignored by the listeners. */
    private final Set<String> consumedEventTypes;

    /** Creates the policy for the event types consumed by this service. */
    public OrganizationEventPolicy() {
        this.consumedEventTypes = Set.of(
                "CHALLENGE_COMPLETED", "CHALLENGE_ABORTED", "ATTEMPT_CORRECTED", "ATTEMPT_CANCELED",
                "CHALLENGE_ARCHIVED", "CHALLENGE_PUBLISHED", "CHALLENGE_RESULT_RECTIFIED", "STUDENT_ENROLLED",
                "STUDENT_UNENROLLED", "COURSE_COHORT_ARCHIVED", "LIFE_CREDITED", "LIFE_DEBITED",
                "LIQUIDATION_REVERSED", "LIQUIDATION_REVERSAL_REJECTED", "CHEST_XP_CREDIT");
    }

    /**
     * Resolves the organization carried by the event.
     * @param envelope parsed event
     * @return event organization, or null for platform-wide and unconsumed events
     * @throws IllegalStateException when a consumed event carries no organization; the
     * listener container retries it and then dead-letters it
     */
    public UUID organizationFor(EventParser.ParsedEnvelope envelope) {
        if (envelope.organizationId() != null) {
            return envelope.organizationId();
        }
        if (GLOBAL_EVENT_TYPES.contains(envelope.eventType())
                || !consumedEventTypes.contains(envelope.eventType())) {
            return null;
        }
        throw new IllegalStateException("Event " + envelope.eventType() + " has no organization_id");
    }
}
