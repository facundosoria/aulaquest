package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;

/**
 * Outcome of resolving an incoming event against the trigger catalog (G02-T12).
 *
 * <p>A missing or inactive trigger is an expected configuration outcome, not an error: both are
 * represented here as normal values so the pipeline can discard the event without failing. A
 * technical failure is intentionally NOT represented here; it propagates as an exception so the
 * Kafka error handling (retry/DLQ) stays distinct from configuration-based discards.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public sealed interface TriggerRoutingDecision {

    /**
     * The event maps to an active trigger; the pipeline continues with its template and channel.
     *
     * @param triggerId resolved trigger business key.
     * @param templateId template associated with the trigger.
     * @param channel delivery channel associated with the trigger.
     */
    record Active(String triggerId, String templateId, TriggerChannel channel) implements TriggerRoutingDecision {
    }

    /**
     * The event maps to a trigger that exists but is administratively disabled.
     *
     * @param triggerId resolved trigger business key.
     */
    record Inactive(String triggerId) implements TriggerRoutingDecision {
    }

    /**
     * The event type has no configured trigger in the catalog.
     */
    record Unknown() implements TriggerRoutingDecision {
    }
}
