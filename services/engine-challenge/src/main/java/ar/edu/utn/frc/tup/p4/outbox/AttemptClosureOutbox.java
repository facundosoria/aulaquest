package ar.edu.utn.frc.tup.p4.outbox;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.events.AttemptExpiredPayload;
import ar.edu.utn.frc.tup.p4.shared.events.AttemptStatusChangedPayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureBonus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosurePayload;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Serializes closure events and records them in the caller's transaction. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptClosureOutbox {
    /** Aggregate type persisted for attempt closure events. */
    public static final String AGGREGATE_TYPE_ATTEMPT = "Attempt";
    /** Aggregate type persisted for attempt reversal events.
     * Closures keep one live row per attempt (V9 partial unique index), and a
     * reversal lives beside its original closure, so it needs its own type. */
    public static final String AGGREGATE_TYPE_ATTEMPT_REVERSAL = "AttemptReversal";
    /** Aggregate type persisted for rectified result events; several live beside one closure. */
    public static final String AGGREGATE_TYPE_ATTEMPT_RECTIFICATION = "AttemptRectification";
    /** Aggregate type persisted for scheduled attempt expiration events. */
    public static final String AGGREGATE_TYPE_ATTEMPT_TIMEOUT = "AttemptTimeout";
    /** Aggregate type persisted for attempt status-change refresh events. */
    public static final String AGGREGATE_TYPE_ATTEMPT_STATUS = "AttemptStatus";
    /** Stable fallback audit actor when the attempt has no student identity. */
    public static final UUID SYSTEM_USER_ID = new UUID(0L, 0L);
    /** Outbox persistence and duplicate-event logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptClosureOutbox.class);

    /** Closure event persistence. */
    private final OutboxEventRepository outboxEvents;
    /** Pure closure payload assembler. */
    private final AttemptClosureEventAssembler assembler;
    /** Jackson 3 mapper for persisted wire payloads. */
    private final ObjectMapper mapper;
    /** Pinned version lookup for exceptional closures. */
    private final ChallengeVersionRepository versions;
    /** Challenge type lookup for exceptional closures. */
    private final ChallengeRepository challenges;
    /** Shared UTC time source for outbox metadata. */
    private final Clock clock;
    /** Reversal event assembly repeating an original closure payload. */
    private final AttemptReversalEventAssembler reversals;
    /** Streak and daily goal claims of each attempt, read to break down its totals. */
    private StudentStreakClaimRepository streakClaims;

    /** Creates the transactional closure outbox adapter.
     * @param outboxRepository outbox persistence
     * @param eventAssembler closure event assembly
     * @param jsonMapper payload serializer
     * @param challengeVersions pinned version lookup
     * @param challengeDefinitions challenge metadata lookup
     * @param timeSource shared UTC clock
     * @param reversalAssembler reversal event assembly
     */
    public AttemptClosureOutbox(
            OutboxEventRepository outboxRepository,
            AttemptClosureEventAssembler eventAssembler,
            ObjectMapper jsonMapper,
            ChallengeVersionRepository challengeVersions,
            ChallengeRepository challengeDefinitions,
            Clock timeSource,
            AttemptReversalEventAssembler reversalAssembler) {
        outboxEvents = outboxRepository;
        assembler = eventAssembler;
        mapper = jsonMapper;
        versions = challengeVersions;
        challenges = challengeDefinitions;
        clock = timeSource;
        reversals = reversalAssembler;
    }

    /** Injects the streak and daily goal claims read; a setter keeps existing constructions unchanged.
     * @param claimRepository streak and daily goal claims of each attempt
     */
    @Autowired(required = false)
    public void setStreakClaims(StudentStreakClaimRepository claimRepository) {
        streakClaims = claimRepository;
    }

    /** Records a completed-attempt event.
     * @param attempt completed attempt
     * @param version version pinned to the attempt
     * @param challenge challenge identity and type
     * @param result persisted academic result
     */
    @Transactional
    public void saveCompletedClosure(
            AttemptEntity attempt,
            ChallengeVersionEntity version,
            ChallengeEntity challenge,
            AttemptResultEntity result) {
        Event<ChallengeClosurePayload> event = assembler.completed(attempt, version, challenge, result, bonusesOf(attempt));
        // The request is kept with the attempt: the outbox payload that carries it can be purged.
        attempt.setLifeDebitRequested(event.payload().resources().subtractLive());
        saveToOutbox(buildEntity(
                attempt, event, AGGREGATE_TYPE_ATTEMPT, ChallengeEventTypes.CHALLENGE_COMPLETED));
    }

    private List<ChallengeClosureBonus> bonusesOf(AttemptEntity attempt) {
        if (streakClaims == null || attempt.getId() == null) {
            return List.of();
        }
        // The claims are stored in this same transaction, before the closure is recorded.
        return streakClaims.findByAttemptId(attempt.getId()).stream()
                .map(claim -> ChallengeClosureBonus.of(claim.getType(), claim.getBonusCoins(), claim.getBonusXp()))
                .toList();
    }

    /** Records an aborted closure with the default performer for its reason.
     * @param attempt exceptionally closed attempt
     * @param reason closure reason
     */
    @Transactional
    public void saveAbortedClosure(AttemptEntity attempt, String reason) {
        ClosurePerformer performer = ClosureReason.ABANDONED.name().equalsIgnoreCase(reason)
                ? ClosurePerformer.student(attempt.getStudentId())
                : ClosurePerformer.system();
        saveAbortedClosure(attempt, reason, performer, null, null);
    }

    /** Records an aborted event with its default performer and a specific cause.
     * @param attempt exceptionally closed attempt
     * @param reason closure reason
     * @param cause specific expiration cause
     */
    @Transactional
    public void saveAbortedClosure(AttemptEntity attempt, String reason, ClosureCause cause) {
        ClosurePerformer performer = ClosureReason.ABANDONED.name().equalsIgnoreCase(reason)
                ? ClosurePerformer.student(attempt.getStudentId())
                : ClosurePerformer.system();
        saveAbortedClosure(attempt, reason, performer, null, cause);
    }

    /** Records an aborted event with an explicit performer and detail.
     * @param attempt exceptionally closed attempt
     * @param reason closure reason
     * @param performer actor responsible for the closure
     * @param detail free-form cancellation detail
     */
    @Transactional
    public void saveAbortedClosure(
            AttemptEntity attempt, String reason, ClosurePerformer performer, String detail) {
        saveAbortedClosure(attempt, reason, performer, detail, null);
    }

    /** Records an aborted event with an explicit cause when a closure has a classified origin.
     * @param attempt exceptionally closed attempt
     * @param reason closure reason
     * @param performer actor responsible for the closure
     * @param detail free-form cancellation detail
     * @param cause specific expiration cause, or null when not applicable
     */
    @Transactional
    public void saveAbortedClosure(
            AttemptEntity attempt, String reason, ClosurePerformer performer, String detail, ClosureCause cause) {
        ChallengeVersionEntity version = attempt.getChallengeVersionId() == null
                ? null
                : versions.findById(attempt.getChallengeVersionId()).orElse(null);
        ChallengeEntity challenge = attempt.getChallengeId() == null
                ? null
                : challenges.findById(attempt.getChallengeId()).orElse(null);
        Event<ChallengeClosurePayload> event = assembler.aborted(
                attempt, version, challenge, reason, performer, detail, cause);
        attempt.setLifeDebitRequested(event.payload().resources().subtractLive());
        saveToOutbox(buildEntity(
                attempt, event, AGGREGATE_TYPE_ATTEMPT, ChallengeEventTypes.CHALLENGE_ABORTED));
    }

    /** Records a reversal event that repeats the original completed closure payload.
     * The reversal asks Accounting to compensate the settlement it applied for
     * the original closure, so the original row must still exist.
     * @param attempt attempt whose settlement is reversed
     * @param originalClosure original CHALLENGE_COMPLETED outbox row
     * @param reason reason written by the requesting staff member
     * @param performer staff actor that requested the reversal
     * @return identity of the persisted reversal event
     */
    @Transactional
    public UUID saveReversal(
            AttemptEntity attempt,
            OutboxEventEntity originalClosure,
            String reason,
            ClosurePerformer performer) {
        Event<JsonNode> event = reversals.reversed(originalClosure, reason, performer);
        saveToOutbox(buildEntity(
                attempt, event, AGGREGATE_TYPE_ATTEMPT_REVERSAL, ChallengeEventTypes.CHALLENGE_REVERSED));
        return event.eventId();
    }

    /** Records a rectified result event, keyed like the closure so a student's events stay in order.
     * @param attemptId rectified attempt
     * @param studentId Kafka key and audit actor
     * @param event envelope carrying the frozen rectification payload
     */
    @Transactional
    public void saveRectifiedResult(UUID attemptId, UUID studentId, Event<?> event) {
        saveRectifiedResult(attemptId, studentId, event, null);
    }

    /** Records a rectified result event that the publisher sends no earlier than {@code publishAt}.
     * @param attemptId rectified attempt
     * @param studentId Kafka key and audit actor
     * @param event envelope carrying the frozen rectification payload
     * @param publishAt earliest publication time, or null to publish on the next poll
     */
    @Transactional
    public void saveRectifiedResult(UUID attemptId, UUID studentId, Event<?> event, LocalDateTime publishAt) {
        saveToOutbox(OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(AGGREGATE_TYPE_ATTEMPT_RECTIFICATION)
                .aggregateId(attemptId)
                .organizationId(event.organizationId())
                .messageKey(studentId.toString())
                .eventType(ChallengeEventTypes.CHALLENGE_RESULT_RECTIFIED)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .publishAt(publishAt)
                .createdBy(studentId)
                .createdAt(LocalDateTime.now(clock))
                .attemptCount(0)
                .build());
    }

    /** Records a scheduled attempt expiration event in the outbox.
     * The timeout consumer must ignore this event when the attempt is no longer STARTED:
     * a late delivery accepted inside the grace period, or an already claimed alarm,
     * leaves a published event that no longer applies.
     * @param attempt started attempt with expiresAt set
     * @param challengeType content type
     * @param publishAt scheduled instant for outbox polling
     * @param onTimeLimit effective time-limit action of the pinned version
     */
    @Transactional
    public void scheduleAttemptExpiration(
            AttemptEntity attempt,
            ChallengeType challengeType,
            LocalDateTime publishAt,
            TimeLimitAction onTimeLimit) {
        Event<AttemptExpiredPayload> event = assembler.expired(attempt, challengeType, onTimeLimit);
        OutboxEventEntity entity = OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(AGGREGATE_TYPE_ATTEMPT_TIMEOUT)
                .aggregateId(attempt.getId())
                .organizationId(attempt.getOrganizationId())
                .messageKey(attempt.getStudentId() == null ? null : attempt.getStudentId().toString())
                .eventType(ChallengeEventTypes.ATTEMPT_EXPIRED)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .publishAt(publishAt)
                .createdBy(attempt.getStudentId() == null ? SYSTEM_USER_ID : attempt.getStudentId())
                .createdAt(LocalDateTime.now(clock))
                .attemptCount(0)
                .build();
        saveToOutbox(entity);
    }

    /** Records a refresh event when an attempt changes status or result without a business event.
     * @param attempt attempt in its new state
     * @param challengeType content type, or null when unknown
     */
    @Transactional
    public void recordStatusChange(AttemptEntity attempt, ChallengeType challengeType) {
        Event<AttemptStatusChangedPayload> event = assembler.statusChanged(attempt, challengeType);
        saveToOutbox(buildEntity(
                attempt, event, AGGREGATE_TYPE_ATTEMPT_STATUS, ChallengeEventTypes.ATTEMPT_STATUS_CHANGED));
    }

    /** Cancels any pending scheduled expiration event for an attempt.
     * Only PENDING rows are cancelled: an already claimed alarm keeps its status
     * and its consumer must ignore it once the attempt left STARTED.
     * @param attemptId attempt identifier
     * @return number of cancelled events
     */
    @Transactional
    public int cancelScheduledExpiration(UUID attemptId) {
        int cancelled = outboxEvents.cancelPendingByAggregateIdAndType(
                attemptId, ChallengeEventTypes.ATTEMPT_EXPIRED,
                OutboxEventStatus.PENDING, OutboxEventStatus.CANCELLED, LocalDateTime.now(clock));
        if (cancelled > 0) {
            LOGGER.info("OUTBOX_EXPIRATION_CANCELLED attemptId={}", attemptId);
        }
        return cancelled;
    }

    /** Advances a pending theoretical timeout alarm to now while preserving its serialized facts.
     * @param attemptId attempt identifier
     * @param publishAt immediate publication time from the shared clock
     * @return number of pending alarms expedited
     */
    @Transactional
    public int expediteScheduledExpiration(UUID attemptId, LocalDateTime publishAt) {
        return outboxEvents.expeditePendingByAggregateIdAndType(
                attemptId, ChallengeEventTypes.ATTEMPT_EXPIRED, OutboxEventStatus.PENDING, publishAt);
    }

    private OutboxEventEntity buildEntity(
            AttemptEntity attempt, Event<?> event, String aggregateType, String eventType) {
        return OutboxEventEntity.builder()
                .id(event.eventId())
                .aggregateType(aggregateType)
                .aggregateId(attempt.getId())
                .organizationId(attempt.getOrganizationId())
                .messageKey(attempt.getStudentId() == null ? null : attempt.getStudentId().toString())
                .eventType(eventType)
                .payload(serialize(event))
                .status(OutboxEventStatus.PENDING)
                .createdBy(attempt.getStudentId() == null ? SYSTEM_USER_ID : attempt.getStudentId())
                .createdAt(LocalDateTime.now(clock))
                .attemptCount(0)
                .build();
    }

    private void saveToOutbox(OutboxEventEntity entity) {
        if (AGGREGATE_TYPE_ATTEMPT.equals(entity.getAggregateType())) {
            if (outboxEvents.insertClosureIfAbsent(entity) == 0) {
                // An open attempt with an active closure is inconsistent: roll the whole callback back.
                throw new DataIntegrityViolationException(
                        "Active Attempt closure already exists (uq_outbox_event_attempt_active) aggregateId="
                                + entity.getAggregateId());
            }
        } else {
            outboxEvents.save(entity);
        }
        LOGGER.info("OUTBOX_EVENT_PERSISTED id={} eventType={} aggregateId={}",
                entity.getId(), entity.getEventType(), entity.getAggregateId());
    }

    private String serialize(Object event) {
        try {
            return mapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            LOGGER.error("Failed to serialize outbox event to JSON: {}", event, exception);
            throw new IllegalStateException("Failed to serialize outbox event to JSON", exception);
        }
    }
}
