package com.utn.socialnotifications.chat.retention.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.common.event.ConfigurationEventOrganization;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka listener on administration events that invalidates the retention policy cache entries a
 * configuration change affects (HU 5/2 - T02).
 *
 * <p>An envelope with {@code organization_id} invalidates only the {@code (organization, key)} entry of
 * that organization; an envelope without it changed the platform default and invalidates the key for
 * every organization. An event for organization A never touches organization B.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class RetentionParameterEventListener {

    /** Consumer group for retention parameter cache invalidation. */
    public static final String GROUP_ID = "tema-11-retention-parameter-cache";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionParameterEventListener.class);

    /** Retention policy provider whose cache is managed. */
    private final RetentionPolicyProvider policyProvider;

    /** Jackson object mapper to parse incoming event envelopes. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the listener.
     *
     * @param provider retention policy provider.
     * @param mapper Jackson object mapper.
     */
    public RetentionParameterEventListener(final RetentionPolicyProvider provider,
                                           final ObjectMapper mapper) {
        this.policyProvider = Objects.requireNonNull(provider, "provider must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Consumes administration events and invalidates the retention policy cache when relevant.
     *
     * @param message raw JSON message.
     * @param acknowledgment Kafka offset acknowledgment.
     */
    @KafkaListener(topics = "${app.kafka.topics.administration-events:administration.events}", groupId = GROUP_ID)
    public void onAdministrationEvent(final String message, final Acknowledgment acknowledgment) {
        try {
            final JsonNode root = objectMapper.readTree(message);
            final String eventType = root.path("event_type").asText(root.path("eventType").asText(""));
            if (!"GLOBAL_CONFIGURATION_CHANGED".equals(eventType)) {
                LOGGER.debug("Ignoring administration event '{}'", eventType);
                return;
            }
            final JsonNode payload = root.path("payload");
            final String paramKey = payload.path("param_key")
                    .asText(payload.path("parameter_key")
                            .asText(payload.path("key").asText(null)));

            final List<String> affected = affectedKeys(paramKey);
            if (affected.isEmpty()) {
                LOGGER.debug("Ignoring administration event '{}' for unrelated parameter '{}'", eventType, paramKey);
            } else {
                invalidate(eventType, root, affected);
            }
        } catch (JacksonException ex) {
            LOGGER.error("Malformed JSON in administration event message. Skipping and acknowledging offset.", ex);
        } finally {
            if (acknowledgment != null) {
                acknowledgment.acknowledge();
            }
        }
    }

    private void invalidate(final String eventType, final JsonNode root, final List<String> keys) {
        final Optional<UUID> organization = organizationOf(root);
        if (organization.isPresent()) {
            LOGGER.info("Invalidating retention policy cache of organization {} due to event '{}' ({})",
                    organization.get(), eventType, keys);
            keys.forEach(key -> policyProvider.invalidate(organization.get(), key));
        } else {
            LOGGER.info("Invalidating retention policy cache of every organization due to event '{}' ({})",
                    eventType, keys);
            keys.forEach(policyProvider::invalidateForAllOrganizations);
        }
    }

    /**
     * Reads the organization of the envelope. An envelope whose organization cannot be read is
     * invalidated for every organization: refreshing a cache is harmless, keeping a stale one is not.
     *
     * @param root parsed event envelope.
     * @return the organization of the envelope, or empty when it cannot be read.
     */
    private static Optional<UUID> organizationOf(final JsonNode root) {
        try {
            return ConfigurationEventOrganization.of(root);
        } catch (IllegalArgumentException malformed) {
            LOGGER.error("Administration event with a malformed organization_id; invalidating every organization",
                    malformed);
            return Optional.empty();
        }
    }

    private static List<String> affectedKeys(final String paramKey) {
        if (paramKey == null || paramKey.isBlank()) {
            return List.of(RetentionPolicyProvider.PARAM_RETENTION_PERIOD, RetentionPolicyProvider.PARAM_WARNING_WINDOW);
        }
        final String normalized = paramKey.trim();
        if (RetentionPolicyProvider.PARAM_RETENTION_PERIOD.equalsIgnoreCase(normalized)) {
            return List.of(RetentionPolicyProvider.PARAM_RETENTION_PERIOD);
        }
        if (RetentionPolicyProvider.PARAM_WARNING_WINDOW.equalsIgnoreCase(normalized)) {
            return List.of(RetentionPolicyProvider.PARAM_WARNING_WINDOW);
        }
        return List.of();
    }
}
