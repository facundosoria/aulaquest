package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNameResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.common.events.PlatformEventTypes;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.SurveyIngestionProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureDiagnostics;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionFailureReport;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchived;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchivedParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchivedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortOutcomeIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySubmittedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjectionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjector;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Consumer of {@code courses.events} (T02), US-08 T2a/T3/T4 and contract §7.1.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CourseEventConsumer {

    /** Event type for survey submission. */
    private static final String SURVEY_SUBMITTED_EVENT_TYPE = "SURVEY_SUBMITTED";

    /** Event type for survey summary closed upon cohort closure (contract §7.1). */
    private static final String SURVEY_SUMMARY_CLOSED_EVENT_TYPE = "SURVEY_SUMMARY_CLOSED";

    /** Event type of an archived cohort, with its final status counts. */
    private static final String COHORT_ARCHIVED_EVENT_TYPE =
            "COURSE_COHORT_ARCHIVED";

    /** Why a COURSE_COHORT_ARCHIVED payload is dead-lettered by its key. */
    private static final String KEY_MISMATCH =
            "COURSE_COHORT_ARCHIVED cohort does not match the record key";

    /** Log line of an event the registry already knew. */
    private static final String DUPLICATE_LOG =
            "Discarded duplicate courses.events eventId={}";

    /** Log line of an event that is going to be processed. */
    private static final String RECEIVED_LOG =
            "Received courses.events eventType={} eventId={} eventVersion={}";

    /** Delivery count for payload validation failures before any retry. */
    private static final int FIRST_DELIVERY = 1;

    /** Counter recording audit write failures in an isolated transaction. */
    private static final String AUDIT_WRITE_FAILURE_COUNTER =
            "backoffice_audit_write_failures_total";

    /** Logical consumer name recorded in the idempotency registry. */
    static final String CONSUMER_NAME = "courses-lifecycle-consumer";

    /** Source team code recorded in the ingestion counters (courses). */
    static final String SOURCE_TEAM = "T02";

    /** Producer identifiers published by current and legacy Courses contracts. */
    private static final Set<String> COURSE_PRODUCERS = Set.of(
            "tema-02-cursos", "tema-02-cursos-matricula");

    /** Envelope shape, payload left as {@link JsonNode} (schema unconfirmed). */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE = new TypeReference<>() { };

    /** JSON mapper used to parse the typed envelope. */
    private final ObjectMapper objectMapper;

    /** Resolves the event organization from the envelope and Kafka metadata. */
    private final KafkaOrganizationResolver organizationResolver;

    /** Rejects course identifiers that were already attributed to another organization. */
    private final CourseOrganizationGuard courseOrganizationGuard;

    /** Distinguishes enrollment partition keys from payload cohort ownership. */
    private final CourseEventIdentityResolver courseEventIdentityResolver;

    /** Idempotency registry used to discard duplicate events (US-08 T3). */
    private final ProcessedEventRegistry processedEventRegistry;

    /** Dead Letter Topic publisher for malformed events (US-08 T4). */
    private final DeadLetterPublisher deadLetterPublisher;

    /** Accepted events and per-team counters of the ingestion monitor. */
    private final IngestionRecorder ingestionRecorder;

    /** Parser of proposed survey payload. */
    private final SurveySubmittedParser surveyParser;

    /** Parser of closed survey summary payload. */
    private final SurveySummaryClosedParser surveySummaryClosedParser;

    /** Ingestion service for survey aggregate. */
    private final SurveyIngestionService surveyIngestion;

    /** Parser of the archived cohort payload (final academic status counts). */
    private final CohortArchivedParser cohortArchivedParser;

    /** Ingestion service for the final status counts of the cohorts. */
    private final CohortOutcomeIngestionService cohortOutcomeIngestion;

    /** Properties flags for T02 ingestion (surveys and archived cohorts). */
    private final SurveyIngestionProperties surveyIngestionProperties;

    /** Parses the five course governance actions without persistence. */
    private final CourseAuditEventParser courseAuditParser;

    /** Projects audit facts within this listener's transaction. */
    private final CourseAuditProjector courseAuditProjector;

    /** Independent course audit kill switch. */
    private final CourseAuditProperties courseAuditProperties;

    /** Best-effort directory boundary used before transaction entry. */
    private final CourseAuditNameResolver courseAuditNameResolver;

    /** Single read-write boundary for all ingestion and projection writes. */
    private final TransactionTemplate transactionTemplate;

    /** Operational signal for isolated audit projection failures. */
    private final MeterRegistry meterRegistry;

    /**
     * Handles a raw Kafka record from {@code courses.events}.
     * Eligible non-duplicate events resolve names before the write transaction
     * so directory I/O stays outside database locks.
     *
     * @param record Kafka record: key per event contract, value = envelope
     */
    @KafkaListener(
            topics = "${ingestion.topics.courses-events}",
            groupId = "${ingestion.consumer.group-id}")
    public void onCourseEvent(ConsumerRecord<String, String> record) {
        EventEnvelope<JsonNode> envelope;
        JsonNode rawEnvelope;
        try {
            rawEnvelope = objectMapper.readTree(record.value());
            envelope = objectMapper.treeToValue(rawEnvelope, objectMapper.constructType(ENVELOPE_TYPE));
        } catch (JsonProcessingException e) {
            String diagnostic = IngestionFailureDiagnostics.describe(e);
            log.error("Malformed envelope on {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), diagnostic);
            transactionTemplate.executeWithoutResult(status -> {
                deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                        "malformed envelope: " + e.getOriginalMessage());
                ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                        SOURCE_TEAM, CONSUMER_NAME, record, null, null,
                        IngestionFailureReason.MALFORMED_ENVELOPE, diagnostic));
            });
            return;
        }

        // A catalog declaration shares this topic but is not a course event: it
        // is a global event that travels without organization, so it is skipped
        // before the organization is resolved, deduplication and the counters.
        if (PlatformEventTypes.PARAMETER_CATALOG_DECLARED.equals(envelope.eventType())) {
            log.debug("Ignored catalog declaration on {} eventId={}", record.topic(), envelope.eventId());
            return;
        }

        try {
            envelope = envelope.withOrganizationId(organizationResolver.resolve(envelope, record));
        } catch (IllegalArgumentException exception) {
            log.error("Invalid organization context on {} partition={} offset={}: {}",
                    record.topic(), record.partition(), record.offset(), exception.getMessage());
            EventEnvelope<JsonNode> rejectedEnvelope = envelope;
            transactionTemplate.executeWithoutResult(status -> {
                deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                        "event organization does not match its trusted context: " + exception.getMessage());
                ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                        SOURCE_TEAM, CONSUMER_NAME, record, rejectedEnvelope, null,
                        IngestionFailureReason.ORGANIZATION_MISMATCH,
                        "event organization does not match its trusted context"));
            });
            return;
        }

        CourseAuditParseResult audit = parseCourseAudit(envelope, rawEnvelope);
        boolean isolatedArchivedAudit = COHORT_ARCHIVED_EVENT_TYPE.equals(envelope.eventType())
                && surveyIngestionProperties.isT02CohortArchivedEnabled();
        boolean eligible = isEligibleForCourseAudit(record, envelope, audit);
        CohortArchivedParseResult preParsedArchived = eligible && isolatedArchivedAudit
                ? cohortArchivedParser.parse(envelope.payload())
                : null;
        CourseAuditNames names = eligible && isAcceptableArchivedSnapshot(record, preParsedArchived)
                && !courseAuditProjector.alreadyProjected(envelope.organizationId(), envelope.eventId().toString())
                ? resolveAuditNames(envelope.organizationId(), audit.getEvent())
                : null;
        EventEnvelope<JsonNode> trustedEnvelope = envelope;
        CoursePreparation preparation = new CoursePreparation(
                audit, preParsedArchived, names, !isolatedArchivedAudit);
        if (!isolatedArchivedAudit) {
            transactionTemplate.executeWithoutResult(
                    status -> processCourseEvent(record, trustedEnvelope, preparation));
            return;
        }
        AtomicBoolean projectAudit = new AtomicBoolean(false);
        transactionTemplate.executeWithoutResult(status -> projectAudit.set(
                processCourseEvent(record, trustedEnvelope, preparation)));
        if (projectAudit.get()) {
            try {
                transactionTemplate.executeWithoutResult(status ->
                        courseAuditProjector.project(audit.getEvent(), trustedEnvelope.eventId().toString(),
                                trustedEnvelope.organizationId(), names));
            } catch (RuntimeException exception) {
                recordIsolatedAuditFailure(record, trustedEnvelope, exception);
            }
        }
    }

    private boolean isEligibleForCourseAudit(ConsumerRecord<String, String> record,
                                             EventEnvelope<JsonNode> envelope,
                                             CourseAuditParseResult audit) {
        if (audit.getOutcome() != CourseAuditParseResult.Outcome.PARSED) {
            return false;
        }
        if (envelope.eventId() == null || envelope.eventType() == null) {
            return false;
        }
        if (!COURSE_PRODUCERS.contains(envelope.producer()) || record.key() == null) {
            return false;
        }
        CourseAuditEvent event = audit.getEvent();
        return event.getCohortId().toString().equals(record.key())
                && !courseOrganizationGuard.isForeignCourse(record.key(), envelope.organizationId());
    }

    private static boolean isAcceptableArchivedSnapshot(ConsumerRecord<String, String> record,
                                                        CohortArchivedParseResult archived) {
        if (archived == null) {
            return true;
        }
        if (archived.kind() == CohortArchivedParseResult.Kind.INVALID) {
            return false;
        }
        return archived.cohort() == null || archived.cohort().courseId().equals(record.key());
    }

    private CourseAuditNames resolveAuditNames(UUID organizationId, CourseAuditEvent event) {
        return courseAuditNameResolver.resolve(organizationId, event.getCohortId(),
                event.getActorId(), event.getProfessorId());
    }

    private void recordIsolatedAuditFailure(ConsumerRecord<String, String> record,
                                            EventEnvelope<JsonNode> envelope,
                                            RuntimeException failure) {
        log.warn("Isolated course audit projection failed for eventId={} eventType={}: {}",
                envelope.eventId(), envelope.eventType(), failure.getClass().getSimpleName());
        meterRegistry.counter(AUDIT_WRITE_FAILURE_COUNTER, "event_type", envelope.eventType()).increment();
        try {
            transactionTemplate.executeWithoutResult(status -> ingestionRecorder.recordFailure(
                    new IngestionFailureReport(SOURCE_TEAM, CONSUMER_NAME, record.topic(),
                            record.partition(), record.offset(), record.key(),
                            envelope.eventId().toString(), envelope.eventType(), envelope.producer(),
                            envelope.organizationId(), IngestionFailureReason.PROCESSING_ERROR,
                            "isolated course audit projection failed", false, FIRST_DELIVERY)));
        } catch (RuntimeException secondary) {
            log.warn("Could not store isolated audit failure for eventId={}: {}",
                    envelope.eventId(), secondary.getClass().getSimpleName());
        }
    }

    /** Parses audit facts without repeating JSON decoding.
     * @param envelope trusted envelope
     * @param rawEnvelope original metadata
     * @return audit parse result or unsupported when disabled
     */
    private CourseAuditParseResult parseCourseAudit(EventEnvelope<JsonNode> envelope, JsonNode rawEnvelope) {
        if (!courseAuditProperties.isEnabled()) {
            return CourseAuditParseResult.unsupported();
        }
        ObjectNode auditEnvelope = rawEnvelope.deepCopy();
        auditEnvelope.put("organization_id", envelope.organizationId().toString());
        return courseAuditParser.parse(auditEnvelope);
    }

    /** Runs lifecycle writes and, when coupled, audit projection in the same TX.
     * @param record original Kafka record
     * @param envelope trusted envelope
     * @param preparation audit facts and names prepared outside the transaction
     * @return true when a deferred audit projection should run in its own TX
     */
    private boolean processCourseEvent(ConsumerRecord<String, String> record, EventEnvelope<JsonNode> envelope,
                                       CoursePreparation preparation) {
        String eventId = envelope.eventId() == null ? null : envelope.eventId().toString();
        String eventType = envelope.eventType();
        if (eventId == null || eventType == null) {
            log.error("Envelope without eventId/eventType on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "envelope without eventId/eventType");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                    IngestionFailureReason.MISSING_IDENTIFIERS, null));
            return false;
        }

        String courseId;
        try {
            courseId = courseEventIdentityResolver.resolve(eventType, record.key(), envelope.payload());
        } catch (IllegalArgumentException invalidIdentity) {
            rejectInvalidCourseIdentity(record, envelope, invalidIdentity.getMessage());
            return false;
        }
        if (!COURSE_PRODUCERS.contains(envelope.producer()) || record.key() == null
                || !courseOrganizationGuard.registerCourse(courseId, envelope.organizationId())) {
            log.error("Course event organization conflicts with its stored course ownership on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "course event organization does not match the stored course organization");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, null, IngestionFailureReason.ORGANIZATION_MISMATCH,
                    "course event organization does not match the stored course organization"));
            return false;
        }

        log.debug("Accepted course ownership eventType={} eventId={} organizationId={} courseId={}",
                eventType, eventId, envelope.organizationId(), courseId);

        CourseAuditParseResult audit = preparation.audit();
        boolean projectInSameTransaction = preparation.projectInSameTransaction();
        boolean auditReady = projectInSameTransaction
                ? projectCourseAudit(record, envelope, audit, preparation.names())
                : validateCourseAuditForLifecycle(record, envelope, audit);
        if (!auditReady) {
            return false;
        }

        if (isSwitchedOff(eventType)) {
            // Lifecycle state remains replayable while its flag is off.
            // The independent audit step may already have stored this event.
            log.debug("{} ignored: its ingestion flag is off", eventType);
            return false;
        }

        if (COHORT_ARCHIVED_EVENT_TYPE.equals(eventType)) {
            boolean lifecycleAccepted = handleCohortArchived(record, envelope, eventId, preparation.archived());
            return !projectInSameTransaction
                    && lifecycleAccepted
                    && audit.getOutcome() == CourseAuditParseResult.Outcome.PARSED;
        }
        if (SURVEY_SUMMARY_CLOSED_EVENT_TYPE.equals(eventType)) {
            handleSurveySummaryClosed(record, envelope, eventId);
            return false;
        }
        if (SURVEY_SUBMITTED_EVENT_TYPE.equals(eventType)) {
            handleSurvey(record, envelope, eventId);
            return false;
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, eventType,
                record.topic(), CONSUMER_NAME)) {
            log.debug(DUPLICATE_LOG, eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return false;
        }

        log.info(RECEIVED_LOG,
                eventType, eventId, envelope.eventVersion());
        ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
        return false;
    }

    /** Rejects malformed enrollment identities before ownership writes.
     * @param record original Kafka record
     * @param envelope envelope with its trusted organization
     * @param reason safe contract failure detail without payload values
     */
    private void rejectInvalidCourseIdentity(ConsumerRecord<String, String> record,
                                             EventEnvelope<JsonNode> envelope, String reason) {
        log.warn("Rejected course ownership identity eventType={} eventId={} organizationId={} reason={}",
                envelope.eventType(), envelope.eventId(), envelope.organizationId(), reason);
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(), reason);
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                IngestionFailureReason.INVALID_PAYLOAD, reason));
    }

    /** Validates audit facts and cohort ownership before lifecycle writes.
     * @param record original Kafka record
     * @param envelope envelope with its trusted organization
     * @param parsed audit facts parsed outside the transaction
     * @return false only when audit validation dead-lettered the record
     */
    private boolean validateCourseAuditForLifecycle(ConsumerRecord<String, String> record,
                                                    EventEnvelope<JsonNode> envelope,
                                                    CourseAuditParseResult parsed) {
        if (parsed.getOutcome() == CourseAuditParseResult.Outcome.UNSUPPORTED) {
            return true;
        }
        if (parsed.getOutcome() == CourseAuditParseResult.Outcome.INVALID) {
            return handleInvalidCourseAudit(record, envelope, parsed.getReason());
        }
        CourseAuditEvent event = parsed.getEvent();
        if (!event.getCohortId().toString().equals(record.key())) {
            rejectCourseAudit(record, envelope, IngestionFailureReason.ORGANIZATION_MISMATCH,
                    "course audit cohort does not match the record key");
            return false;
        }
        return true;
    }

    /** Projects audit facts before lifecycle flags and deduplication.
     * @param record original Kafka record
     * @param envelope envelope with its trusted organization
     * @param parsed audit facts parsed outside the transaction
     * @param names historical names resolved outside the transaction
     * @return false only when audit validation dead-lettered the record
     */
    private boolean projectCourseAudit(ConsumerRecord<String, String> record,
                                       EventEnvelope<JsonNode> envelope, CourseAuditParseResult parsed,
                                       CourseAuditNames names) {
        if (!validateCourseAuditForLifecycle(record, envelope, parsed)) {
            return false;
        }
        if (parsed.getOutcome() != CourseAuditParseResult.Outcome.PARSED) {
            return true;
        }
        CourseAuditEvent event = parsed.getEvent();
        CourseAuditProjectionOutcome outcome = courseAuditProjector.project(
                event, envelope.eventId().toString(), envelope.organizationId(), names);
        // Otherwise the existing lifecycle path owns the single counter update.
        if (isSwitchedOff(envelope.eventType()) && outcome != CourseAuditProjectionOutcome.DISABLED) {
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope,
                    outcome == CourseAuditProjectionOutcome.DUPLICATE
                            ? IngestionOutcome.DUPLICATE : IngestionOutcome.PROCESSED);
        }
        return true;
    }

    /** Keeps archive lifecycle ingestion independent of audit validation.
     * @param record original Kafka record
     * @param envelope trusted envelope
     * @param reason safe audit validation diagnostic
     * @return whether lifecycle processing may continue
     */
    private boolean handleInvalidCourseAudit(ConsumerRecord<String, String> record,
                                            EventEnvelope<JsonNode> envelope, String reason) {
        if (!COHORT_ARCHIVED_EVENT_TYPE.equals(envelope.eventType())) {
            rejectCourseAudit(record, envelope, IngestionFailureReason.INVALID_PAYLOAD,
                    "malformed course audit payload: " + reason);
            return false;
        }
        JsonNode cohortId = envelope.payload() == null ? null : envelope.payload().get("course_cohort_id");
        if (cohortId == null && envelope.payload() != null) {
            cohortId = envelope.payload().get("courseCohortId");
        }
        if (cohortId != null && cohortId.isTextual() && !cohortId.textValue().trim().equals(record.key())) {
            rejectCourseAudit(record, envelope, IngestionFailureReason.ORGANIZATION_MISMATCH,
                    "course audit cohort does not match the record key");
            return false;
        }
        ingestionRecorder.recordFailure(new IngestionFailureReport(SOURCE_TEAM, CONSUMER_NAME,
                record.topic(), record.partition(), record.offset(), record.key(),
                envelope.eventId().toString(), envelope.eventType(), envelope.producer(),
                envelope.organizationId(), IngestionFailureReason.INVALID_PAYLOAD,
                "malformed course audit projection payload: " + reason, false, FIRST_DELIVERY));
        return true;
    }

    /** Rejects audit payloads without reserving their event identity.
     * @param record original Kafka record
     * @param envelope trusted envelope
     * @param reason monitor classification
     * @param detail safe field-level diagnostic
     */
    private void rejectCourseAudit(ConsumerRecord<String, String> record, EventEnvelope<JsonNode> envelope,
                                   IngestionFailureReason reason, String detail) {
        deadLetterPublisher.publish(record.topic(), record.key(), record.value(), detail);
        ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                SOURCE_TEAM, CONSUMER_NAME, record, envelope,
                reason == IngestionFailureReason.ORGANIZATION_MISMATCH ? null : envelope.organizationId(),
                reason, detail));
    }

    // Dead-lettering: if parsing or course matching fails, the event goes to
    // the DLT without reserving its eventId, so a malformed redelivery is not
    // deduplicated: each failure stays traceable and a fix can be reprocessed.
    /**
     * Ingests the survey submission payload; the caller already checked the flag.
     * @param record Kafka consumer record
     * @param envelope parsed envelope
     * @param eventId the event identifier for tracing
     */
    private void handleSurvey(ConsumerRecord<String, String> record,
                              EventEnvelope<JsonNode> envelope,
                              String eventId) {
        Optional<SurveyAnswered> parsed = surveyParser.parse(envelope.payload());
        if (parsed.isEmpty()) {
            log.warn("Discarded unparseable SURVEY_SUBMITTED payload for eventId={}", eventId);
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "unparseable SURVEY_SUBMITTED payload");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                    IngestionFailureReason.INVALID_PAYLOAD, "unparseable SURVEY_SUBMITTED payload"));
            return;
        }

        if (!parsed.get().courseId().equals(record.key())) {
            // Only the record key was checked against the organization:
            // a payload naming another course would write into a course
            // this organization does not own.
            log.error("SURVEY_SUBMITTED payload course differs from the record key on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "SURVEY_SUBMITTED course does not match the record key");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, null,
                    IngestionFailureReason.ORGANIZATION_MISMATCH, "SURVEY_SUBMITTED course does not match the record key"));
            return;
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, envelope.eventType(),
                record.topic(), CONSUMER_NAME)) {
            log.debug(DUPLICATE_LOG, eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return;
        }

        log.info(RECEIVED_LOG,
                envelope.eventType(), eventId, envelope.eventVersion());
        surveyIngestion.record(parsed.get().withOrganizationId(envelope.organizationId()));
        ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
    }

    // Dead-lettering: same rule as handleSurvey, a failed record reaches the
    // DLT without reserving its eventId.
    /**
     * Ingests the closed survey summary; the caller already checked the flag.
     *
     * @param record Kafka consumer record
     * @param envelope parsed envelope
     * @param eventId the event identifier for tracing
     */
    private void handleSurveySummaryClosed(ConsumerRecord<String, String> record,
                                          EventEnvelope<JsonNode> envelope,
                                          String eventId) {
        Optional<SurveySummaryClosed> parsed = surveySummaryClosedParser.parse(envelope.payload());
        if (parsed.isEmpty()) {
            log.warn("Discarded unparseable or privacy-violating SURVEY_SUMMARY_CLOSED payload for eventId={}", eventId);
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "unparseable or privacy-violating SURVEY_SUMMARY_CLOSED payload");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                    IngestionFailureReason.INVALID_PAYLOAD,
                    "unparseable or privacy-violating SURVEY_SUMMARY_CLOSED payload"));
            return;
        }

        if (!parsed.get().courseId().equals(record.key())) {
            // Only the record key was checked against the organization:
            // a payload naming another course would overwrite a summary
            // this organization does not own.
            log.error("SURVEY_SUMMARY_CLOSED payload course differs from the record key on {} partition={} offset={}",
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(),
                    "SURVEY_SUMMARY_CLOSED course does not match the record key");
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, null,
                    IngestionFailureReason.ORGANIZATION_MISMATCH,
                    "SURVEY_SUMMARY_CLOSED course does not match the record key"));
            return;
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, envelope.eventType(),
                record.topic(), CONSUMER_NAME)) {
            log.debug(DUPLICATE_LOG, eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return;
        }

        log.info(RECEIVED_LOG,
                envelope.eventType(), eventId, envelope.eventVersion());
        surveyIngestion.recordClosed(parsed.get().withOrganizationId(envelope.organizationId()));
        ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
    }

    // Persists archived cohort counts; malformed DLT, empty reserves id.
    private boolean handleCohortArchived(ConsumerRecord<String, String> record,
                                         EventEnvelope<JsonNode> envelope,
                                         String eventId,
                                         CohortArchivedParseResult preParsedArchived) {
        CohortArchivedParseResult parsed = preParsedArchived != null
                ? preParsedArchived
                : cohortArchivedParser.parse(envelope.payload());
        if (parsed.kind() == CohortArchivedParseResult.Kind.INVALID) {
            String reason = "malformed COURSE_COHORT_ARCHIVED payload: " + parsed.reason();
            log.warn("Discarded {} for eventId={}", reason, eventId);
            deadLetterPublisher.publish(record.topic(), record.key(), record.value(), reason);
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, envelope.organizationId(),
                    IngestionFailureReason.INVALID_PAYLOAD, reason));
            return false;
        }

        CohortArchived cohort = parsed.cohort();
        if (cohort != null && !cohort.courseId().equals(record.key())) {
            // Only the record key was checked against the organization: a
            // payload naming another cohort would overwrite counts this
            // organization does not own.
            log.error("{} on {} partition={} offset={}", KEY_MISMATCH,
                    record.topic(), record.partition(), record.offset());
            deadLetterPublisher.publish(record.topic(), record.key(),
                    record.value(), KEY_MISMATCH);
            ingestionRecorder.recordFailure(IngestionFailureReport.deadLettered(
                    SOURCE_TEAM, CONSUMER_NAME, record, envelope, null,
                    IngestionFailureReason.ORGANIZATION_MISMATCH, KEY_MISMATCH));
            return false;
        }

        if (!processedEventRegistry.shouldProcess(envelope.organizationId(), eventId, envelope.eventType(),
                record.topic(), CONSUMER_NAME)) {
            log.debug(DUPLICATE_LOG, eventId);
            ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.DUPLICATE);
            return true;
        }

        log.info(RECEIVED_LOG,
                envelope.eventType(), eventId, envelope.eventVersion());
        if (cohort != null) {
            cohortOutcomeIngestion.record(cohort.withOrganizationId(envelope.organizationId()));
        } else {
            log.debug("COURSE_COHORT_ARCHIVED eventId={} has no counts", eventId);
        }
        ingestionRecorder.record(SOURCE_TEAM, record.topic(), envelope, IngestionOutcome.PROCESSED);
        return true;
    }

    // The surveys and the archived cohorts each have their own flag.
    private boolean isSwitchedOff(String eventType) {
        if (isSurveyEvent(eventType)) {
            return !surveyIngestionProperties.isT02SurveyEnabled();
        }
        return COHORT_ARCHIVED_EVENT_TYPE.equals(eventType)
                && !surveyIngestionProperties.isT02CohortArchivedEnabled();
    }

    private static boolean isSurveyEvent(String eventType) {
        return SURVEY_SUBMITTED_EVENT_TYPE.equals(eventType) || SURVEY_SUMMARY_CLOSED_EVENT_TYPE.equals(eventType);
    }

    /** Pre-transaction parsing and lookup state passed into transaction A.
     * @param audit parsed course governance audit facts
     * @param archived pre-parsed archive counts payload when enabled
     * @param names resolved historical names
     * @param projectInSameTransaction whether audit projection shares transaction A
     */
    private record CoursePreparation(CourseAuditParseResult audit, CohortArchivedParseResult archived,
                                     CourseAuditNames names, boolean projectInSameTransaction) {
    }
}
