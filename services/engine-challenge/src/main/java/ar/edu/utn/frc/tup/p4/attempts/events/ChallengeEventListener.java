package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.RetryableContentEventException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalCorrectionFacts;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Dispatches content and attempt facts from the shared challenge event topic. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeEventListener {
    /** Permanent event rejection and deferred theoretical finalization are auditable. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeEventListener.class);
    /** Current event contract version. */
    private static final int EVENT_VERSION = 1;
    /** Counter of events acknowledged without processing. */
    private static final String SKIPPED_METRIC = "challenge.events.skipped";
    /** Bounded skip classification tag. */
    private static final String REASON_TAG = "reason";
    /** Envelope is not valid JSON. */
    private static final String MALFORMED_JSON = "malformed-json";
    /** Attempt fact refers to an unknown attempt. */
    private static final String ATTEMPT_NOT_FOUND = "attempt-not-found";
    /** Attempt fact refers to an unknown challenge. */
    private static final String CHALLENGE_NOT_FOUND = "challenge-not-found";
    /** Attempt fact carries an invalid identity or value. */
    private static final String INVALID_ARGUMENT = "invalid-argument";
    /** Attempt fact conflicts permanently with the stored state. */
    private static final String PERMANENT_STATE = "permanent-state";
    /** A Tema 04 or Tema 05 producer name the engine does not accept (#295). */
    private static final String UNLISTED_PRODUCER = "unlisted-producer";
    /** Envelope field carrying the event identity. */
    private static final String EVENT_ID_FIELD = "event_id";
    /** Log line of an event acknowledged without processing. */
    private static final String SKIPPED_LOG = "CHALLENGE_EVENT_SKIPPED producer={} eventType={} eventId={} reason={}";

    /** Envelope parser and accepted Tema 04 and Tema 05 producers, by content owner. */
    private final ChallengeEventEnvelopes envelopes;
    /** Existing new-capability content receipt owner. */
    private final ContentConfirmation content;
    /** Publishes the draft as soon as its content is confirmed. */
    private final ChallengeLifecycle lifecycle;
    /** Transactional attempt fact transitions. */
    private final AttemptFactTransitions transitions;
    /** Theoretical grade rectifications of completed attempts. */
    private AttemptGradeRectification rectifications;
    /** Practical-service fact translation. */
    private final PracticalAttemptFactReader practicalFacts;
    /** Theoretical-service fact translation. */
    private final TheoreticalAttemptFactReader theoreticalFacts;
    /** Application telemetry registry. */
    private final MeterRegistry meters;

    /** @param eventEnvelopes envelope parser and accepted producers
     * @param contentConfirmation first-content receipt use case
     * @param challengeLifecycle publication after content confirmation
     * @param factTransitions attempt fact transitions
     * @param practical practical authoritative reads
     * @param theoretical theoretical authoritative reads
     * @param registry skipped-event metrics */
    public ChallengeEventListener(ChallengeEventEnvelopes eventEnvelopes, ContentConfirmation contentConfirmation,
            ChallengeLifecycle challengeLifecycle, AttemptFactTransitions factTransitions,
            PracticalAttemptFactReader practical, TheoreticalAttemptFactReader theoretical, MeterRegistry registry) {
        envelopes = eventEnvelopes;
        content = contentConfirmation;
        lifecycle = challengeLifecycle;
        transitions = factTransitions;
        practicalFacts = practical;
        theoreticalFacts = theoretical;
        meters = registry;
        LOGGER.info("CHALLENGE_EVENT_PRODUCERS practical={} theoretical={}",
                envelopes.practicalProducers(), envelopes.theoreticalProducers());
    }

    /** Injects the rectification use case; a required setter keeps the constructor within the parameter limit.
     * @param gradeRectifications theoretical grade rectifications
     */
    @Autowired
    public void setRectifications(AttemptGradeRectification gradeRectifications) {
        rectifications = gradeRectifications;
    }

    /** Consumes a UTF-8 JSON envelope.
     * @param message event payload
     */
    @KafkaListener(id = "practical-content", topics = "${app.kafka.topic.practical-events:challenges.events}",
            groupId = "${app.kafka.consumer.practical-group-id:engine-challenge-service}",
            containerFactory = "practicalContentListenerFactory")
    public void onMessage(String message) {
        JsonNode event = parseEnvelope(message);
        if (event == null) {
            return;
        }
        String producer = envelopes.field(event, "producer");
        String type = envelopes.field(event, "event_type");
        Optional<ChallengeType> owner = envelopes.ownerOf(producer);
        if (owner.isEmpty()) {
            reportUnlisted(event, producer, type);
            return;
        }
        ChallengeType challengeType = owner.get();
        boolean contentEvent = envelopes.isContentEvent(challengeType, type);
        boolean attemptEvent = envelopes.isAttemptEvent(type);
        if (!contentEvent && !attemptEvent) {
            return;
        }
        JsonNode version = event.path("event_version");
        if (!version.isIntegralNumber() || version.intValue() != EVENT_VERSION) {
            throw new UnprocessableChallengeEventException("Unsupported practical event version");
        }
        dispatchEvent(event, producer, type, challengeType, contentEvent);
    }

    /** Makes a rename the engine was not told about visible; other foreign events stay silent.
     * @param event parsed event envelope
     * @param producer producer that is not accepted
     * @param type event type
     */
    private void reportUnlisted(JsonNode event, String producer, String type) {
        if (envelopes.isUnlistedContentProducer(producer)) {
            LOGGER.warn(SKIPPED_LOG,
                    producer, type, envelopes.field(event, EVENT_ID_FIELD), UNLISTED_PRODUCER);
            meters.counter(SKIPPED_METRIC, REASON_TAG, UNLISTED_PRODUCER).increment();
        }
    }

    /** Parses an incoming JSON message envelope safely.
     * @param message raw incoming message string
     * @return parsed JSON root or null if malformed
     */
    private JsonNode parseEnvelope(String message) {
        try {
            return envelopes.parse(message);
        } catch (JacksonException malformed) {
            LOGGER.warn("CHALLENGE_EVENT_SKIPPED reason={}", MALFORMED_JSON, malformed);
            meters.counter(SKIPPED_METRIC, REASON_TAG, MALFORMED_JSON).increment();
            throw new UnprocessableChallengeEventException("Malformed challenge JSON", malformed);
        }
    }

    /** Dispatches a verified challenge event to content or attempts.
     * @param event parsed event envelope
     * @param producer origin service producer identifier
     * @param type event type
     * @param challengeType content owner of the producer
     * @param contentEvent whether the event concerns content confirmation
     */
    private void dispatchEvent(JsonNode event, String producer, String type, ChallengeType challengeType,
            boolean contentEvent) {
        if (contentEvent) {
            confirmContent(event, challengeType);
            return;
        }
        try {
            UUID eventId = UUID.fromString(event.path(EVENT_ID_FIELD).asText());
            JsonNode payload = event.path("payload");
            UUID attemptId = UUID.fromString(payload.path("attempt_id").asText());
            envelopes.requireAttemptOrganization(event, attemptId);
            UUID organizationId = UUID.fromString(envelopes.field(event, "organization_id"));
            handleAttempt(eventId, payload, type, challengeType, organizationId);
        } catch (AttemptNotFoundException | ChallengeNotFoundException | IllegalArgumentException permanent) {
            // No snapshot recovers a rectification, and losing one leaves the next PENDING forever: keep it replayable.
            if (AttemptGradeRectification.RECTIFIED.equals(type)) {
                throw new UnprocessableChallengeEventException("Invalid grade rectification", permanent);
            }
            LOGGER.warn(SKIPPED_LOG,
                    producer, type, event.path(EVENT_ID_FIELD).asText(), permanent.getMessage());
            meters.counter(SKIPPED_METRIC, REASON_TAG, classify(permanent)).increment();
            throw new UnprocessableChallengeEventException("Invalid attempt event", permanent);
        } catch (IllegalStateException stateException) {
            if (isPermanent(stateException)) {
                LOGGER.warn(SKIPPED_LOG,
                        producer, type, event.path(EVENT_ID_FIELD).asText(), stateException.getMessage());
                meters.counter(SKIPPED_METRIC, REASON_TAG, PERMANENT_STATE).increment();
                throw new UnprocessableChallengeEventException("Invalid attempt state", stateException);
            }
            throw stateException;
        }
    }

    /** Records a first-content event and publishes the draft it confirms.
     * An invalid event is parked at once and an event without organization keeps its own policy; any
     * other failure is marked retryable, so its redelivery is bounded instead of holding the partition.
     * @param event parsed event envelope
     * @param challengeType content owner of the producer
     */
    private void confirmContent(JsonNode event, ChallengeType challengeType) {
        try {
            UUID eventId = UUID.fromString(event.path(EVENT_ID_FIELD).asText());
            UUID challengeId = UUID.fromString(event.path("payload").path("challenge_id").asText());
            envelopes.requireChallengeOrganization(event, challengeId);
            content.record(eventId, challengeId, challengeType);
            lifecycle.publishConfirmedDraft(challengeId);
        } catch (AttemptNotFoundException | ChallengeNotFoundException | IllegalArgumentException permanent) {
            throw new UnprocessableChallengeEventException("Invalid content event", permanent);
        } catch (RuntimeException failure) {
            throw retryable(failure);
        }
    }

    /** Marks a content-event failure as retryable unless it already carries its own policy.
     * @param failure content-event failure
     * @return the classified failure itself, or the failure wrapped as retryable
     */
    private static RuntimeException retryable(RuntimeException failure) {
        if (failure instanceof UnprocessableChallengeEventException
                || failure instanceof MissingEventOrganizationException) {
            return failure;
        }
        return new RetryableContentEventException(failure);
    }

    /** Maps a permanent rejection to its bounded metric reason.
     * @param permanent rejection raised while processing an attempt fact
     * @return metric reason tag value
     */
    private String classify(Exception permanent) {
        if (permanent instanceof AttemptNotFoundException) {
            return ATTEMPT_NOT_FOUND;
        }
        if (permanent instanceof ChallengeNotFoundException) {
            return CHALLENGE_NOT_FOUND;
        }
        return INVALID_ARGUMENT;
    }

    /** Dispatches attempt finalization or correction facts to domain transitions.
     * @param eventId unique event identity
     * @param payload event payload node
     * @param type event type string (FINALIZED or CORRECTED)
     * @param challengeType practical or theoretical challenge
     * @param organizationId organization in the event envelope
     */
    private void handleAttempt(UUID eventId, JsonNode payload, String type, ChallengeType challengeType,
            UUID organizationId) {
        UUID attemptId = UUID.fromString(payload.path("attempt_id").asText());
        switch (type) {
            case AttemptFactTransitions.FINALIZED -> resolveSubmission(attemptId, payload, challengeType, organizationId)
                    .ifPresent(submitted -> transitions.applyFinalization(eventId, attemptId, submitted, challengeType));
            case AttemptFactTransitions.CORRECTED -> transitions.correctAttempt(eventId, attemptId,
                    PracticalCorrectionFacts.readEvent(attemptId, payload, challengeType,
                            envelopes.correction(payload, challengeType)), challengeType);
            case AttemptGradeRectification.RECTIFIED -> rectify(eventId, attemptId, payload, challengeType);
            default -> throw new IllegalArgumentException("Unsupported attempt event type");
        }
    }

    /** Translates a grade rectification from Tema 04 (contract G04-Motor v0.4, section 5.2) or Tema 05.
     * Practical extra fields such as {@code correction_id} are ignored.
     * @param eventId unique event identity
     * @param attemptId Motor attempt identity
     * @param payload event payload node
     * @param challengeType content owner of the producer
     */
    private void rectify(UUID eventId, UUID attemptId, JsonNode payload, ChallengeType challengeType) {
        GradeRectificationFact fact = envelopes.rectification(attemptId, payload, challengeType);
        String status = rectifications.apply(eventId, fact, challengeType);
        LOGGER.info("GRADE_RECTIFICATION_RECEIVED attemptId={} eventId={} revision={} status={}",
                attemptId, eventId, fact.gradeRevision(), status);
    }

    /** Resolves the submission instant from the event or authoritative fact reader.
     * @param attemptId Motor attempt identity
     * @param payload event payload node
     * @param challengeType practical or theoretical challenge
     * @param organizationId organization in the event envelope
     * @return authoritative submission instant, or empty when deferred
     */
    private Optional<Instant> resolveSubmission(UUID attemptId, JsonNode payload, ChallengeType challengeType,
            UUID organizationId) {
        JsonNode payloadTimestamp = payload.path("submitted_at");
        if (!payloadTimestamp.isMissingNode() && !payloadTimestamp.isNull() && !payloadTimestamp.asText().isBlank()) {
            try {
                return Optional.of(Instant.parse(payloadTimestamp.asText()));
            } catch (DateTimeParseException invalidTimestamp) {
                LOGGER.warn("CHALLENGE_EVENT_INVALID_TIMESTAMP attemptId={} timestamp={}",
                        attemptId, payloadTimestamp.asText(), invalidTimestamp);
            }
        }
        try {
            Optional<Instant> submitted = challengeType == ChallengeType.PRACTICAL
                    ? Optional.ofNullable(practicalFacts.submittedAt(attemptId, organizationId))
                    : theoreticalFacts.findSubmission(attemptId, organizationId);
            if (submitted.isEmpty()) {
                LOGGER.warn("{}_FINALIZATION_DEFERRED attemptId={} reason=not-finalized-remotely",
                        challengeType, attemptId);
            }
            return submitted;
        } catch (RestClientException | TheoreticalAttemptProvisioningException
                | PracticalAttemptProvisioningException | IllegalStateException failure) {
            LOGGER.warn("{}_FINALIZATION_DEFERRED attemptId={} reason={}",
                    challengeType, attemptId, failure.getMessage());
            return Optional.empty();
        }
    }

    /** Determines if an IllegalStateException is permanent.
     * @param ex state exception thrown during attempt processing
     * @return true if the event cannot succeed on retry
     */
    private boolean isPermanent(IllegalStateException ex) {
        String msg = ex.getMessage();
        if (msg == null) {
            return false;
        }
        return msg.contains("Attempt is not open for submission")
                || msg.contains("Practical event ID reused with different content")
                || msg.contains("Attempt is not awaiting its first practical correction")
                || msg.contains("Practical attempt already has an academic result")
                || msg.contains("Practical event ID reused with a different minimum constraint")
                || msg.contains("Original correction minimum constraint cannot be replaced")
                || msg.contains("The original academic version is unavailable");
    }
}
