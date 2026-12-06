package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import lombok.RequiredArgsConstructor;

/** Resolves repeat rewards independently of grades and retry budgets. */
@RequiredArgsConstructor
public class AttemptRewardEligibility {
    /** Definitive approvals, including attempts closed before this policy existed. */
    private final AttemptRepository attempts;
    /** Serializes the student's reward decisions and streak claims. */
    private final StreakScopeLock scopeLock;

    /**
     * Freezes the exclusion before the closing transaction calculates rewards.
     * The advisory lock lasts until commit or rollback, so concurrent closures
     * cannot both observe a challenge without an approval.
     *
     * @param attempt locked attempt being closed within the caller's transaction
     */
    public void suppressRepeatRewards(AttemptEntity attempt) {
        if (attempt.isRewardsSuppressed() || attempt.getCategory() == ChallengeCategory.RECOVERY) {
            return;
        }
        scopeLock.lock(attempt.getCourseId(), attempt.getStudentId());
        if (alreadyApproved(attempt)) {
            attempt.setRewardsSuppressed(true);
        }
    }

    /**
     * Reads prior approvals without changing the attempt, including for previews.
     * NORMAL and LLM approvals both entitle the challenge; RECOVERY attempts never do.
     *
     * @param attempt current attempt, excluded from the lookup
     * @return whether its challenge already has a definitive approval
     */
    public boolean alreadyApproved(AttemptEntity attempt) {
        return attempt.getCategory() != ChallengeCategory.RECOVERY
                && attempts.existsCompletedRewardApproval(attempt.getOrganizationId(), attempt.getStudentId(),
                        attempt.getChallengeId(), attempt.getCourseId(), attempt.getId());
    }
}
