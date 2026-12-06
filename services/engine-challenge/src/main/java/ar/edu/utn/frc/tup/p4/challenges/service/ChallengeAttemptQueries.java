package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptStatusResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads challenge attempts for professor and administrator review. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@SuppressWarnings("PMD.CommentSize")
public class ChallengeAttemptQueries {
    /** Challenge access policy, including organization and cohort scope. */
    private final ChallengeAccess challengeAccess;
    /** Persistence for attempts ordered by their start time. */
    private final AttemptRepository attempts;

    /** Pages attempts newest first, optionally filtered by status (issue #493).
     * Enforces that the caller is the author of the challenge or has administrator privileges.
     * @param challengeId challenge identity
     * @param status optional status filter
     * @param pageable requested page, already bounded by the controller
     * @param caller authenticated user
     * @throws ChallengeOwnershipException if caller is not the challenge author nor an administrator
     * @return one page of professor-facing attempt summaries
     */
    public ChallengeAttemptPageResponse listByChallenge(UUID challengeId, AttemptStatus status, Pageable pageable,
            CurrentUser caller) {
        challengeAccess.readable(challengeId, caller);
        UUID organizationId = caller.organizationId();
        Page<AttemptEntity> matching = status == null
                ? attempts.findByChallengeIdAndOrganizationIdOrderByStartedAtDescIdDesc(
                        challengeId, organizationId, pageable)
                : attempts.findByChallengeIdAndOrganizationIdAndStatusOrderByStartedAtDescIdDesc(
                        challengeId, organizationId, status, pageable);
        return new ChallengeAttemptPageResponse(
                matching.getContent().stream().map(ChallengeAttemptQueries::response).toList(),
                matching.getNumber(), matching.getSize(), matching.getTotalElements(), matching.getTotalPages());
    }

    private static AttemptStatusResponse response(AttemptEntity attempt) {
        ClosureReason reason = null;
        if (attempt.getClosureReason() != null) {
            try {
                reason = ClosureReason.valueOf(attempt.getClosureReason());
            } catch (IllegalArgumentException ignored) {
                // Preserve the legacy null response for unrecognized stored reasons.
            }
        }
        return new AttemptStatusResponse(attempt.getId(), attempt.getStatus(), reason,
                attempt.getStartedAt(), attempt.getSubmittedAt(), attempt.getCompletedAt());
    }
}
