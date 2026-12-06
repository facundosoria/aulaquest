package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.impl.AuditActorNameLookup;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.LlmCredentialAuditParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjectionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.LlmCredentialAuditProjector;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Handles {@code PROVIDER_CREDENTIAL_*} events arriving on {@code llm.events},
 * resolving actor names and projecting idempotently. It must run outside a
 * transaction: the name lookup is I/O and only the write opens one.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmCredentialAuditIngestionHandler {

    /** Every credential audit event type contains it: a cheap check before parsing. */
    private static final String EVENT_TYPE_MARKER = "PROVIDER_CREDENTIAL_";

    /** Envelope shape, payload left as {@link JsonNode}. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };

    /** JSON mapper used to decode the envelope. */
    private final ObjectMapper objectMapper;
    /** Parser for T07 provider credential audit events. */
    private final LlmCredentialAuditEventParser parser;
    /** Resolves and validates the owning organization of the record. */
    private final KafkaOrganizationResolver organizationResolver;
    /** Best-effort directory lookup for actor display names. */
    private final AuditActorNameLookup actorNameLookup;
    /** Idempotent projector into {@code administration.audit_entry}. */
    private final LlmCredentialAuditProjector projector;
    /** Dead-letter publisher for invalid credential audit payloads. */
    private final DeadLetterPublisher deadLetterPublisher;
    /** Ingestion monitor recorder for processed, duplicate, and dead-lettered records. */
    private final IngestionRecorder ingestionRecorder;
    /** Transaction boundary for audit projection and dead-letter recording. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Handles a {@code llm.events} record when it is a credential audit event.
     * @param record Kafka record from {@code llm.events}
     * @return true if handled; false for unrelated event types
     */
    public boolean handleIfCredentialAudit(ConsumerRecord<String, String> record) {
        if (record.value() == null || !record.value().contains(EVENT_TYPE_MARKER)) {
            return false;
        }
        LlmCredentialAuditParseResult result = parser.parse(record.value());
        if (result.getOutcome() == LlmCredentialAuditParseResult.Outcome.UNSUPPORTED) {
            return false;
        }
        EventEnvelope<JsonNode> envelope = readEnvelopeQuietly(record.value());
        if (result.getOutcome() == LlmCredentialAuditParseResult.Outcome.INVALID) {
            deadLetterInvalidPayload(record, envelope, result.getReason());
            return true;
        }
        if (envelope == null) {
            deadLetterInvalidPayload(record, null, "envelope could not be decoded");
            return true;
        }

        LlmCredentialAuditEvent event = result.getEvent();
        UUID organizationId;
        try {
            organizationId = organizationResolver.resolve(envelope, record);
        } catch (IllegalArgumentException exception) {
            deadLetterOrgMismatch(record, envelope, exception.getMessage());
            return true;
        }

        String eventId = event.getEventId().toString();
        String actorName = projector.alreadyProjected(organizationId, eventId)
                ? null : resolveActorName(organizationId, event.getActorId());

        EventEnvelope<JsonNode> trustedEnvelope = envelope.withOrganizationId(organizationId);
        transactionTemplate.executeWithoutResult(status -> {
            CourseAuditProjectionOutcome outcome = projector.project(event, eventId, organizationId, actorName);
            if (outcome == CourseAuditProjectionOutcome.DISABLED) {
                log.debug("Credential audit projection is off; skipped event {}", eventId);
                return;
            }
            IngestionOutcome ingestionOutcome = outcome == CourseAuditProjectionOutcome.DUPLICATE
                    ? IngestionOutcome.DUPLICATE : IngestionOutcome.PROCESSED;
            ingestionRecorder.record(LlmEventConsumer.SOURCE_TEAM, record.topic(), trustedEnvelope, ingestionOutcome);
        });
        return true;
    }

    private EventEnvelope<JsonNode> readEnvelopeQuietly(String json) {
        try {
            return objectMapper.readValue(json, ENVELOPE_TYPE);
        } catch (JsonProcessingException exception) {
            log.warn("Unexpected envelope parse failure after credential audit parse: {}",
                    IngestionFailureDiagnostics.describe(exception));
            return null;
        }
    }

    private String resolveActorName(UUID organizationId, String actorId) {
        if (organizationId == null || !StringUtils.hasText(actorId)) {
            return null;
        }
        try {
            Map<String, String> names = actorNameLookup.namesOf(List.of(actorId), organizationId);
            return names == null ? null : names.get(actorId);
        } catch (RuntimeException exception) {
            log.warn("Actor directory lookup unavailable for credential audit; proceeding without name");
            return null;
        }
    }

    private void deadLetterInvalidPayload(ConsumerRecord<String, String> record,
                                          EventEnvelope<JsonNode> envelope, String reason) {
        log.error("Dead-lettered {} credential audit partition={} offset={}: {}",
                record.topic(), record.partition(), record.offset(), reason);
        transactionTemplate.executeWithoutResult(status -> {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "invalid credential audit payload: " + reason);
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    LlmEventConsumer.SOURCE_TEAM, LlmCredentialAuditProjector.CONSUMER, record,
                    envelope, envelope == null ? null : envelope.organizationId(),
                    IngestionFailureReason.INVALID_PAYLOAD, reason));
        });
    }

    private void deadLetterOrgMismatch(ConsumerRecord<String, String> record,
                                       EventEnvelope<JsonNode> envelope, String detail) {
        log.error("Invalid organization context on {} credential audit partition={} offset={}: {}",
                record.topic(), record.partition(), record.offset(), detail);
        transactionTemplate.executeWithoutResult(status -> {
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "event organization does not match its trusted context: " + detail);
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    LlmEventConsumer.SOURCE_TEAM, LlmCredentialAuditProjector.CONSUMER, record,
                    envelope, null, IngestionFailureReason.ORGANIZATION_MISMATCH,
                    "event organization does not match its trusted context"));
        });
    }
}
