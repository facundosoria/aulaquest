package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.CourseAiPermissionProvider;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Live authority boundary in front of an original plan model operation.
 *
 * <p>The master permission is resolved from its port outside the reservation transaction. When a
 * {@link CourseAiPermissionProvider} bean is present it keeps priority and stays fail closed: a null
 * answer is unavailable, so an unknown permission never becomes a grant. When no provider exists, the
 * switch frozen with the attempt is the interim authority: the master permission is reported as enabled
 * and the switch, passed separately to the reservation, is what blocks (off goes to teacher review with
 * the practical-switch reason). That is a deliberate product decision: the switch already
 * means "the teacher enabled AI for the challenge and the course has AI" at attempt creation, so a
 * course that disables AI after an attempt started is not re-checked until a live provider exists.
 * Both gates (switch and permission) must still hold. No provider call, fallback evaluator or
 * academic publication happens here: the answer only decides whether the ledger may allocate one of
 * the operations the pinned plan authorises.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class GradingPlanInferenceAdmission {

    /** Original run identity, read outside the reservation transaction. */
    private final GradingPlanRunJpaRepository runs;
    /** Frozen practical switch and course of the attempt. */
    private final AttemptJpaRepository attempts;
    /** Live master permission; absent outside an equipped deployment. */
    private final ObjectProvider<CourseAiPermissionProvider> permissions;
    /** Durable reservation inside its own transaction. */
    private final GradingPlanRunService coordinator;

    /**
     * Reserves the operation only when the live gates and the pinned plan allow it.
     * @param claim current original item claim
     * @param request trusted prepared original input
     * @param now reservation instant
     * @return the original operation identity, empty when waiting or sent to the teacher
     */
    public Optional<UUID> reserve(GradingPlanRunService.Claim claim, GradingInferenceRequest request, Instant now) {
        String attemptId = runs.findAttemptIdentity(claim.runId())
                .orElseThrow(() -> new GradingPlanConflictException("The original grading run is unavailable"));
        var attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new GradingPlanConflictException("The original attempt is unavailable"));
        boolean frozenSwitch = attempt.isLlmAllowed();
        return coordinator.reserveLlm(claim, request, frozenSwitch,
                permissionOf(attempt.getCourseCohortId()), now);
    }

    /**
     * A present provider is authoritative and fail closed; without one the frozen switch is the authority.
     * @param courseCohortId course the attempt belongs to
     * @return the provider permission (unavailable when null), or enabled when there is no provider
     */
    private AiPermission permissionOf(String courseCohortId) {
        var provider = permissions.getIfAvailable();
        if (provider == null) {
            return AiPermission.ENABLED;
        }
        AiPermission permission = provider.resolve(courseCohortId);
        return permission == null ? AiPermission.UNAVAILABLE : permission;
    }
}
