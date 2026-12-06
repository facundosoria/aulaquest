package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * Publishes platform events independently of the sandbox mode. Every event
 * (content persisted, attempt finalized, final correction) is recorded in the
 * durable outbox inside the caller's transaction, and the dispatcher delivers
 * it to the broker afterwards: a broker outage, a crash right after the
 * commit or a disabled bus delays the delivery instead of losing the event.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class EventPublisher {

    /**
     * Topic, event types, producer name and destination of the events this
     * service publishes.
     */
    private final PlatformEventBusProperties properties;

    /** Durable delivery queue; joins the caller's database transaction. */
    private final PlatformEventOutboxService outbox;

    /** Challenge roots supply the local organization for content events. */
    private final PracticalChallengeJpaRepository challenges;

    /** Attempt roots supply the local organization for attempt events. */
    private final AttemptJpaRepository attempts;

    /**
     * Publishes the {@code PracticalContentPersisted} event: fired once, the
     * first time a challenge's content becomes complete, keyed by the
     * challenge so the events of one challenge keep their order.
     * @param payload the challenge and content ids
     */
    public void publishPracticalContentPersisted(PracticalContentPersistedPayload payload) {
        PracticalChallengeEntity challenge = challenges.findById(payload.getChallengeId())
                .orElseThrow(() -> new IllegalStateException("Cannot enqueue an event for a missing challenge"));
        outbox.enqueue(properties.getPracticalContentPersistedEventType(), payload.getChallengeId(),
                PlatformEventAggregateType.CHALLENGE, organizationId(challenge.getOrganizationId()), payload);
    }

    /**
     * Tells whether the content of a challenge was already announced to Motor.
     * @param challengeId the challenge
     * @return true when its {@code PracticalContentPersisted} event was ever enqueued
     */
    public boolean practicalContentAnnounced(String challengeId) {
        return outbox.hasEvent(properties.getPracticalContentPersistedEventType(), challengeId);
    }

    /**
     * Publishes the {@code AttemptFinalized} event: fired the moment a
     * student's attempt is locked as submitted, keyed by the attempt.
     * @param payload the attempt id and the instant it was frozen
     */
    public void publishAttemptFinalized(AttemptFinalizedPayload payload) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(payload.getAttemptId())
                .orElseThrow(() -> new IllegalStateException("Cannot enqueue an event for a missing attempt"));
        outbox.enqueue(properties.getAttemptFinalizedEventType(), payload.getAttemptId(),
                PlatformEventAggregateType.ATTEMPT, attemptOrganizationId(attempt),
                AttemptEventPayloads.finalized(payload, attempt));
    }

    /**
     * Publishes the {@code ChallengeCorrected} event: fired when an attempt
     * reaches its final correction, keyed by the attempt so all the events of
     * one attempt keep their order. The dispatcher sends only committed rows.
     * @param payload the attempt, its quality and the final status
     */
    public void publishChallengeCorrected(ChallengeCorrectedPayload payload) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(payload.attemptId())
                .orElseThrow(() -> new IllegalStateException("Cannot enqueue an event for a missing attempt"));
        outbox.enqueue(properties.getChallengeCorrectedEventType(), payload.attemptId(),
                PlatformEventAggregateType.ATTEMPT, attemptOrganizationId(attempt),
                AttemptEventPayloads.corrected(payload, attempt));
    }

    private UUID attemptOrganizationId(AttemptEntity attempt) {
        UUID attemptOrganizationId = organizationId(attempt.getOrganizationId());
        UUID challengeOrganizationId = organizationId(attempt.getPracticalChallenge().getOrganizationId());
        if (!attemptOrganizationId.equals(challengeOrganizationId)) {
            throw new IllegalStateException("Attempt and challenge have different organizations");
        }
        return attemptOrganizationId;
    }

    private UUID organizationId(UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalStateException("Cannot enqueue a platform event without an organization");
        }
        return organizationId;
    }

    /**
     * Publishes the {@code ChallengeGradeRectified} event: fired when a
     * professor confirms a new final grade, keyed by the attempt so it stays
     * ordered after the {@code ChallengeCorrected} of the same attempt. It
     * joins the caller's transaction, so a rollback drops it with the
     * adjustment it describes.
     * @param payload the adjustment, as Motor reads it
     */
    public void publishGradeRectified(GradeRectifiedPayload payload) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(payload.attemptId())
                .orElseThrow(() -> new IllegalStateException("Cannot enqueue an event for a missing attempt"));
        outbox.enqueue(properties.getGradeRectifiedEventType(), payload.attemptId(),
                PlatformEventAggregateType.ATTEMPT, attemptOrganizationId(attempt), payload);
    }

    /**
     * Publishes the {@code PARAMETER_CATALOG_DECLARED} event: the snapshot of the dynamic parameters this
     * service reads. It is keyed by the owner microservice ({@code T05_PRACTICES}), not by a business id.
     * It is global: the only event stored without an organization.
     * @param payload the owner, the catalog version and the parameters
     */
    public void publishParameterCatalogDeclared(ParameterCatalogDeclaredPayload payload) {
        outbox.enqueue(properties.getParameterCatalogDeclaredEventType(), payload.ownerMicroservice(),
                PlatformEventAggregateType.CATALOG, null, payload);
    }
}
