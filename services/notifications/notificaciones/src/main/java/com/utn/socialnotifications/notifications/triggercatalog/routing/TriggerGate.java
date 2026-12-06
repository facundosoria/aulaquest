package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Admits an event into the notification pipeline only when its trigger is active,
 * logging the skip reason otherwise (G02-T12, G02-T13).
 */
@Component
public class TriggerGate {

    /** Trigger catalog resolver. */
    private final TriggerResolver triggerResolver;

    /** Structured skip logger for unknown/inactive triggers. */
    private final TriggerSkipLogger triggerSkipLogger;

    /**
     * Creates the gate.
     *
     * @param resolver trigger catalog resolver.
     * @param skipLogger structured skip logger.
     */
    public TriggerGate(final TriggerResolver resolver, final TriggerSkipLogger skipLogger) {
        this.triggerResolver = resolver;
        this.triggerSkipLogger = skipLogger;
    }

    /**
     * Resolves the event's active trigger.
     *
     * @param envelope parsed event envelope.
     * @return the active trigger, or empty when the event was skipped.
     */
    public Optional<TriggerRoutingDecision.Active> route(final EventEnvelope<?> envelope) {
        TriggerRoutingDecision routing = triggerResolver.resolve(envelope.eventType());
        if (routing instanceof TriggerRoutingDecision.Active active) {
            return Optional.of(active);
        }
        TriggerSkipReason reason = routing instanceof TriggerRoutingDecision.Inactive
                ? TriggerSkipReason.TRIGGER_INACTIVE
                : TriggerSkipReason.TRIGGER_NOT_FOUND;
        triggerSkipLogger.logSkipped(envelope.eventId(), envelope.eventType(), envelope.producer(), reason);
        return Optional.empty();
    }
}
