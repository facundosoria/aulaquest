package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressAccessPolicy;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeResultsPublishedPayload;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes closed attempt results of a node ahead of an exam or challenge close (#614).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptResultsPublicationService {

    /** Structured audit logger for manual results publication. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptResultsPublicationService.class);

    /** Closed attempt states eligible for manual publication (never PENDING_MANUAL or open attempts). */
    private static final List<AttemptStatus> PUBLISHABLE_STATUSES =
            List.of(AttemptStatus.COMPLETED, AttemptStatus.FAILED);

    /** Attempt persistence. */
    private final AttemptRepository attempts;
    /** Course assignment and organization access checks. */
    private final ProgressAccessPolicy accessPolicy;
    /** Outbox publisher for CHALLENGE_RESULTS_PUBLISHED events. */
    private final ChallengeResultsPublishedOutbox outbox;
    /** Decision clock for publication timestamps. */
    private final Clock clock;

    /**
     * Marks matching closed unpublished attempts of a node as published and emits one outbox event
     * when at least one attempt was updated.
     *
     * @param requester authenticated staff user
     * @param requesterRoles authenticated roles
     * @param courseId course cohort identifier
     * @param nodeId roadmap node identifier
     * @param challengeId challenge identifier
     * @param request optional scope (student_id) and audit reason
     * @return publication summary with the count of attempts updated by this call
     */
    @Transactional
    public PublishAttemptResultsResponse publish(
            CurrentUser requester,
            Collection<String> requesterRoles,
            UUID courseId,
            UUID nodeId,
            UUID challengeId,
            PublishAttemptResultsRequest request) {
        UUID studentId = request == null ? null : request.studentId();
        String reason = request == null ? null : request.reason();
        if (reason != null && reason.length() > AttemptReversalRequest.REASON_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Publication reason exceeds " + AttemptReversalRequest.REASON_MAX_LENGTH + " characters");
        }
        accessPolicy.validateCourseAccess(requester.id(), requesterRoles, requester.organizationId(), courseId);

        // ponytail: publication marks existing closed attempts; an attempt submitted afterwards
        // stays hidden until close or a new publication.
        List<AttemptEntity> candidates = attempts.findUnpublishedClosedNodeAttempts(
                requester.organizationId(), courseId, nodeId, challengeId, studentId, PUBLISHABLE_STATUSES);

        Instant publishedAt = clock.instant();
        if (!candidates.isEmpty()) {
            for (AttemptEntity attempt : candidates) {
                attempt.setResultsPublishedAt(publishedAt);
                attempt.setResultsPublishedBy(requester.id());
                attempt.setResultsPublishedReason(reason);
            }
            attempts.saveAll(candidates);
            List<UUID> attemptIds = candidates.stream().map(AttemptEntity::getId).toList();
            ChallengeResultsPublishedPayload payload = new ChallengeResultsPublishedPayload(
                    courseId, nodeId, challengeId, studentId, attemptIds, requester.id(), publishedAt);
            outbox.recordResultsPublished(requester.organizationId(), payload);
        }

        LOGGER.info("ATTEMPT_RESULTS_PUBLISHED actorId={} organizationId={} courseId={} nodeId={} "
                        + "challengeId={} studentId={} publishedAttempts={}",
                requester.id(), requester.organizationId(), courseId, nodeId, challengeId, studentId,
                candidates.size());

        return new PublishAttemptResultsResponse(
                courseId, nodeId, challengeId, studentId, candidates.size(), publishedAt);
    }
}
