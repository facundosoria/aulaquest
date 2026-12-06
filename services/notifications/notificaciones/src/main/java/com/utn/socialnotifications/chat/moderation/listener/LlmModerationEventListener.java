package com.utn.socialnotifications.chat.moderation.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.dto.LlmDecisionExpiredPayload;
import com.utn.socialnotifications.chat.moderation.dto.LlmDecisionResolvedPayload;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.LlmDecision;
import com.utn.socialnotifications.chat.moderation.model.LlmSeverity;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.service.ChatModerationIncidentService;
import com.utn.socialnotifications.chat.moderation.service.TextNormalizationService;
import com.utn.socialnotifications.chat.service.ModerationHoldService;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kafka listener consuming deferred moderation verdicts from llm-service.
 *
 * <p>Listens on topic {@code llm.events} for:
 * <ul>
 *   <li>{@code MODERATION_DECISION_RESOLVED}: deferred verdict (ALLOW or BLOCK)</li>
 *   <li>{@code MODERATION_DECISION_EXPIRED}: 24h timeout routed to manual review</li>
 * </ul>
 */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals", "checkstyle:DesignForExtension"})
public class LlmModerationEventListener {

    /** Group ID specified by the moderation contract for chat consumers. */
    public static final String CONSUMER_GROUP = "tema-11-chat";

    /** Event type for resolved deferred decisions. */
    public static final String EVENT_RESOLVED = "MODERATION_DECISION_RESOLVED";

    /** Event type for expired unresolved candidate decisions. */
    public static final String EVENT_EXPIRED = "MODERATION_DECISION_EXPIRED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(
            LlmModerationEventListener.class);

    /** Hold service for applying deferred verdicts to stored messages. */
    private final ModerationHoldService holdService;

    /** Service that owns the moderation incident rows and idempotency tracking. */
    private final ChatModerationIncidentService incidentService;

    /** Capa 0 cache service to index newly approved candidate hashes. */
    private final ApprovedMessageCacheService cacheService;

    /** Text normalization service for computing canonical hashes. */
    private final TextNormalizationService normalizationService;

    /** Jackson object mapper for event and payload deserialization. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the event listener with all required dependencies.
     *
     * @param modHoldService hold service for resolving message state.
     * @param incService service owning the moderation incident rows.
     * @param appCache approved message cache.
     * @param normService text normalization service.
     * @param mapper Jackson object mapper.
     */
    @Autowired
    public LlmModerationEventListener(
            final ModerationHoldService modHoldService,
            final ChatModerationIncidentService incService,
            final ApprovedMessageCacheService appCache,
            final TextNormalizationService normService,
            final ObjectMapper mapper) {
        this.holdService = Objects.requireNonNull(modHoldService);
        this.incidentService = Objects.requireNonNull(incService);
        this.cacheService = Objects.requireNonNull(appCache);
        this.normalizationService = Objects.requireNonNull(normService);
        this.objectMapper = Objects.requireNonNull(mapper);
    }

    /**
     * Legacy constructor kept for backward compatibility in tests.
     *
     * @param modHoldService hold service for resolving message state.
     * @param incService service owning the moderation incident rows.
     * @param appCache approved message cache.
     * @param normService text normalization service.
     * @param mapper Jackson object mapper.
     * @param legacyRepo unused legacy repository parameter.
     */
    public LlmModerationEventListener(
            final ModerationHoldService modHoldService,
            final ChatModerationIncidentService incService,
            final ApprovedMessageCacheService appCache,
            final TextNormalizationService normService,
            final ObjectMapper mapper,
            final Object legacyRepo) {
        this(modHoldService, incService, appCache, normService, mapper);
    }

    /**
     * Consumes incoming events from the llm.events Kafka topic.
     *
     * @param rawPayload raw JSON envelope string.
     */
    @KafkaListener(topics = "${app.kafka.topics.llm-events:llm.events}",
            groupId = "${app.kafka.consumer.group-id:tema-11-chat}")
    @Transactional
    public void onLlmEvent(final String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }

        try {
            final JsonNode rootNode = objectMapper.readTree(rawPayload);
            final String eventType = extractString(rootNode, "event_type", "eventType");
            if (eventType == null) {
                return;
            }

            final UUID eventId = extractUuid(rootNode, "event_id", "eventId");
            if (eventId != null && incidentService.isEventProcessed(eventId)) {
                LOGGER.debug("Skipping already processed llm event {}", eventId);
                return;
            }

            final JsonNode payloadNode = rootNode.get("payload");
            if (payloadNode == null) {
                return;
            }

            if (EVENT_RESOLVED.equals(eventType)) {
                processResolved(payloadNode);
            } else if (EVENT_EXPIRED.equals(eventType)) {
                processExpired(payloadNode);
            }

            if (eventId != null) {
                incidentService.markEventProcessed(eventId);
            }
        } catch (final JsonProcessingException ex) {
            LOGGER.warn("Malformed JSON received on llm.events: {}",
                    ex.getMessage());
        }
    }

    private String extractString(final JsonNode node, final String... fieldNames) {
        for (final String field : fieldNames) {
            final JsonNode child = node.get(field);
            if (child != null && !child.isNull() && !child.asText().isBlank()) {
                return child.asText();
            }
        }
        return null;
    }

    private UUID extractUuid(final JsonNode node, final String... fieldNames) {
        final String raw = extractString(node, fieldNames);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (final IllegalArgumentException ex) {
            LOGGER.warn("Invalid UUID in event: {}", raw);
            return null;
        }
    }

    private void processResolved(final JsonNode payloadNode)
            throws JsonProcessingException {
        final LlmDecisionResolvedPayload payload = objectMapper.treeToValue(
                payloadNode, LlmDecisionResolvedPayload.class);

        if (payload.decision() == LlmDecision.ALLOW) {
            applyAllowed(payload.messageId());
        } else if (payload.decision() == LlmDecision.BLOCK) {
            applyBlocked(payload);
        }
    }

    private void applyAllowed(final UUID messageId) {
        holdService.resolve(messageId, ModerationStatus.ALLOWED);
        LOGGER.info("Deferred decision ALLOW applied for message {}.", messageId);
    }

    private void applyBlocked(final LlmDecisionResolvedPayload payload) {
        final boolean isHigh = payload.severity() == LlmSeverity.HIGH;

        final ChatModerationIncident incident = incidentService.recordDeferredBlock(
                payload.messageId(),
                isHigh ? ModerationSeverity.HIGH : ModerationSeverity.MEDIUM,
                payload.category() != null ? payload.category().name() : "OTHER",
                isHigh,
                payload.decisionId());

        if (isHigh) {
            LOGGER.warn("HIGH severity deferred violation for message {}. Alerting docente and admins.",
                    payload.messageId());
            holdService.resolveBlockedWithAlert(
                    payload.messageId(),
                    incident.getIncidentId(),
                    incident.getCategory(),
                    payload.decisionId()
            );
        } else {
            holdService.resolve(payload.messageId(), ModerationStatus.BLOCKED);
        }
    }

    private void processExpired(final JsonNode payloadNode)
            throws JsonProcessingException {
        final LlmDecisionExpiredPayload payload = objectMapper.treeToValue(
                payloadNode, LlmDecisionExpiredPayload.class);

        holdService.resolve(payload.messageId(), ModerationStatus.BLOCKED);

        incidentService.recordExpired(payload.messageId(), "EXPIRED_MANUAL_REVIEW");

        LOGGER.warn("Message {} expired in LLM queue. Routed to manual review.",
                payload.messageId());
    }
}
