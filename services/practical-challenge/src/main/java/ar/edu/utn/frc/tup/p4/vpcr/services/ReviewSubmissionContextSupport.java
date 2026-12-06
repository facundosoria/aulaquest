package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;

import org.springframework.stereotype.Component;

import java.time.Instant;

/** Resolves and validates the server-owned VPCR content context. */
@Component
final class ReviewSubmissionContextSupport {
    /** Published content status. */
    private static final String READY_STATUS = "READY";
    /** Attempt repository. */
    private final AttemptJpaRepository attemptRepository;
    /** Challenge repository. */
    private final ReviewChallengeJpaRepository challengeRepository;
    /** Content version repository. */
    private final ReviewContentVersionJpaRepository versionRepository;

    ReviewSubmissionContextSupport(AttemptJpaRepository attempts, ReviewChallengeJpaRepository challenges,
            ReviewContentVersionJpaRepository versions) {
        this.attemptRepository = attempts;
        this.challengeRepository = challenges;
        this.versionRepository = versions;
    }

    Context secureContext(String attemptId, String callerId) {
        AttemptEntity attempt = attemptAndOwnership(attemptId, callerId);
        Instant now = Instant.now();
        if (attempt.getDeadline() != null && now.isAfter(attempt.getDeadline())) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_INLINE_DEADLINE_PASSED,
                    "The deadline of attempt " + attemptId + " has passed");
        }
        return contextFor(attempt);
    }

    AttemptEntity attemptAndOwnership(String attemptId, String callerId) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallengeForUpdate(attemptId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge content not found"));
        if (callerId == null || !AttemptOwnership.isOwner(attempt, callerId) || !isVpcr(attempt)) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    "Review challenge content not found");
        }
        // An asynchronous opening accepts a review once the clock runs.
        if (attempt.awaitsActivation()) {
            throw new AttemptNotActivatedException(attempt.getId());
        }
        return attempt;
    }

    Context contextFor(AttemptEntity attempt) {
        ReviewChallengeEntity content = pinnedContent(attempt, attempt.getPracticalChallenge().getId());
        ReviewContentVersionEntity version = pinnedVersion(attempt, content);
        return new Context(attempt, content, version);
    }

    String snapshot(Context context) {
        return context.version() == null ? context.content().getDiff() : context.version().getDiff();
    }

    private ReviewChallengeEntity pinnedContent(AttemptEntity attempt, String challengeId) {
        if (versionRepository != null && attempt.getVpcrContentVersionId() != null) {
            return versionRepository.findByIdAndStatus(attempt.getVpcrContentVersionId(), READY_STATUS)
                    .map(ReviewContentVersionEntity::getContent)
                    .orElseThrow(() -> notPublished("The VPCR version pinned to the attempt is not ready"));
        }
        if (versionRepository != null) {
            throw notPublished("The VPCR attempt has no pinned content version");
        }
        return challengeRepository.findByChallengeId(challengeId).filter(value -> READY_STATUS.equals(value.getStatus()))
                .orElseThrow(() -> notPublished("Review challenge content is not ready"));
    }

    private ReviewContentVersionEntity pinnedVersion(AttemptEntity attempt, ReviewChallengeEntity content) {
        if (versionRepository == null) {
            return null;
        }
        if (attempt.getVpcrContentVersionId() != null) {
            return versionRepository.findByIdAndStatus(attempt.getVpcrContentVersionId(), READY_STATUS)
                    .orElseThrow(() -> notPublished("The VPCR version pinned to the attempt is not ready"));
        }
        if (content.getId() == null) {
            throw notPublished("The VPCR attempt has no content version");
        }
        return versionRepository.findFirstByContentIdAndStatusOrderByVersionNumberDesc(content.getId(), READY_STATUS)
                .orElseThrow(() -> notPublished("Review challenge content is not ready"));
    }

    private boolean isVpcr(AttemptEntity attempt) {
        return attempt.getPracticalChallenge().getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(attempt.getPracticalChallenge().getChallengeType().getId())
                .filter(type -> type == ar.edu.utn.frc.tup.p4.enums.ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                .isPresent();
    }

    private VpcrValidationException notPublished(String message) {
        return new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED, message);
    }

    record Context(AttemptEntity attempt, ReviewChallengeEntity content, ReviewContentVersionEntity version) { }
}
