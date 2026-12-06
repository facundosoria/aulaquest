package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Resolves the student-safe VPCR content pinned to an attempt. */
@Service
public class ReviewContentStudentService {
    /** Attempt repository. */
    private final AttemptJpaRepository attemptRepository;
    /** Version repository. */
    private final ReviewContentVersionJpaRepository versionRepository;
    /** Student response mapper. */
    private final ReviewChallengeContentSupport contentSupport;

    /** Creates the student content service.
     * @param attempts attempt repository
     * @param versions version repository
     * @param mapper JSON mapper
     */
    public ReviewContentStudentService(AttemptJpaRepository attempts,
            ReviewContentVersionJpaRepository versions,
            ObjectMapper mapper) {
        this.attemptRepository = attempts;
        this.versionRepository = versions;
        this.contentSupport = new ReviewChallengeContentSupport(mapper, new ReviewDiffService());
    }

    /** Reads only the immutable content selected for an attempt.
     * @param attemptId attempt identifier
     * @param callerId authenticated attempt owner
     * @return student-safe content when present
     */
    @Transactional(readOnly = true)
    public Optional<ReviewContentStudentResponse> findReadyContentForAttempt(
            String attemptId, String callerId) {
        var attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new VpcrValidationException(
                        ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge content not found"));
        var challengeType = attempt.getPracticalChallenge().getChallengeType();
        var type = challengeType == null
                ? Optional.<ChallengeType>empty()
                : PracticalChallengeCatalog.typeOfId(challengeType.getId());
        if (callerId == null || !AttemptOwnership.isOwner(attempt, callerId)
                || type.isEmpty() || type.get() != ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
            throw new VpcrValidationException(
                    ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    "Review challenge content not found");
        }
        // An asynchronous opening shows its content once the clock runs.
        if (attempt.awaitsActivation()) {
            throw new AttemptNotActivatedException(attempt.getId());
        }
        if (attempt.getVpcrContentVersionId() != null) {
            return Optional.of(versionRepository.findByIdAndStatus(attempt.getVpcrContentVersionId(), "READY")
                    .map(contentSupport::studentResponse)
                    .orElseThrow(() -> new VpcrValidationException(
                            ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                            "The VPCR pinned content version is not published")));
        }
        throw new VpcrValidationException(
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                "The VPCR attempt has no pinned content version");
    }
}
