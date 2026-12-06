package com.utn.socialnotifications.notifications.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerRoutingDecision;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Builds one notification per recipient using the trigger channel and template.
 */
@Component
public class NotificationComposer {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationComposer.class);

    /** Payload converted into template variables. */
    private static final TypeReference<Map<String, Object>> PAYLOAD_AS_MAP = new TypeReference<>() { };

    /** Resolves recipients from the per-event-type policy. */
    private final NotificationRecipientResolver recipientResolver;

    /** Renders the approved template of an event type. */
    private final NotificationTemplateEngine templateEngine;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the composer.
     *
     * @param recipients recipient resolver.
     * @param engine template engine.
     * @param mapper JSON mapper.
     */
    public NotificationComposer(final NotificationRecipientResolver recipients,
                                final NotificationTemplateEngine engine,
                                final ObjectMapper mapper) {
        this.recipientResolver = recipients;
        this.templateEngine = engine;
        this.objectMapper = mapper;
    }

    /**
     * Builds one notification per recipient.
     *
     * @param envelope admitted event.
     * @param trigger active trigger of the event.
     * @return notifications to deliver; empty when no recipient resolves.
     */
    public List<Notification> compose(final EventEnvelope<?> envelope, final TriggerRoutingDecision.Active trigger) {
        return switch (trigger.channel()) {
            case IN_APP -> composeInApp(envelope, trigger);
            default -> {
                LOGGER.warn("Unsupported trigger channel '{}' for event type '{}'; skipping",
                        trigger.channel(), envelope.eventType());
                yield List.of();
            }
        };
    }

    private List<Notification> composeInApp(final EventEnvelope<?> envelope,
                                            final TriggerRoutingDecision.Active trigger) {
        UUID organizationId = recipientResolver.resolveOrganization(envelope);
        List<UUID> recipients = recipientResolver.resolve(envelope);
        if (recipients.isEmpty()) {
            return List.of();
        }
        Function<UUID, Notification> factory = contentFactory(envelope, trigger, organizationId);
        return recipients.stream().map(factory).toList();
    }

    private Function<UUID, Notification> contentFactory(final EventEnvelope<?> envelope,
                                                        final TriggerRoutingDecision.Active trigger,
                                                        final UUID organizationId) {
        RenderedNotification rendered = templateEngine.render(envelope.eventType(), variables(envelope.payload()));
        if (rendered.templateFound() && Objects.equals(trigger.templateId(), rendered.templateId())) {
            return recipientId -> Notification.rendered(
                    envelope, recipientId, organizationId, rendered.title(), rendered.body(), objectMapper);
        }
        LOGGER.warn("Trigger {} expects template {} but the approved template for eventType={} is {}; "
                        + "delivering eventId={} with the raw payload",
                trigger.triggerId(), trigger.templateId(), envelope.eventType(), rendered.templateId(),
                envelope.eventId());
        return recipientId -> Notification.from(envelope, recipientId, organizationId, objectMapper);
    }

    private Map<String, Object> variables(final Object payload) {
        if (payload == null) {
            return Map.of();
        }
        try {
            Map<String, Object> raw = objectMapper.convertValue(payload, PAYLOAD_AS_MAP);
            if (raw == null || raw.isEmpty()) {
                return Map.of();
            }
            return raw;
        } catch (IllegalArgumentException notAnObject) {
            return Map.of();
        }
    }
}
