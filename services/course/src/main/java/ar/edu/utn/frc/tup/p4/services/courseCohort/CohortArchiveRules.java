package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.ChallengeAttemptsClient;
import ar.edu.utn.frc.tup.p4.clients.LlmPendingEvaluationsClient;
import ar.edu.utn.frc.tup.p4.clients.PendingEvaluations;
import ar.edu.utn.frc.tup.p4.dtos.CohortArchiveConflictCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Checks that nothing academic is left pending before a cohort is archived.
 * Each failed rule is a 409 with its own reason. Motor de Desafios and then
 * llm-service are asked last, right before archiving and never cached, so a
 * rejection Cursos can decide alone never depends on them.
 */
@Component
public class CohortArchiveRules {

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Counts the open challenge attempts of the cohort in Motor de Desafios. */
    private final ChallengeAttemptsClient challengeAttemptsClient;

    /** Counts the cohort evaluations still without a grade in llm-service. */
    private final LlmPendingEvaluationsClient pendingEvaluationsClient;

    /**
     * Creates the rules with their dependencies.
     *
     * @param enrollments persistence for Enrollments
     * @param attemptsClient open attempts lookup in Motor de Desafios
     * @param evaluationsClient pending evaluations lookup in llm-service
     */
    public CohortArchiveRules(EnrollmentRepository enrollments,
                              ChallengeAttemptsClient attemptsClient,
                              LlmPendingEvaluationsClient evaluationsClient) {
        this.enrollmentRepository = enrollments;
        this.challengeAttemptsClient = attemptsClient;
        this.pendingEvaluationsClient = evaluationsClient;
    }

    /**
     * Rejects the archive when any rule fails.
     *
     * @param cohort cohort about to be archived
     */
    public void assertCanArchive(CourseCohort cohort) {
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new CohortArchiveConflictException(CohortArchiveConflictCodeDto.COHORT_NOT_ACTIVE,
                    "Only an ACTIVE Course Cohort can be archived");
        }
        UUID cohortId = cohort.getId();
        assertNoPendingEnrollments(cohortId);
        assertEveryEnrollmentHasFinalStatus(cohortId);
        assertNoOpenChallengeAttempts(cohort);
        assertNoPendingLlmEvaluations(cohort);
    }

    private void assertNoPendingEnrollments(UUID cohortId) {
        long pending = enrollmentRepository.countByCourseCohortIdAndStatusInAndActiveTrue(
                cohortId, List.of(EnrollmentStatus.PENDING));
        if (pending > 0) {
            throw new CohortArchiveConflictException(CohortArchiveConflictCodeDto.PENDING_ENROLLMENTS,
                    pending + " enrollment request(s) are still PENDING");
        }
    }

    private void assertEveryEnrollmentHasFinalStatus(UUID cohortId) {
        long missing = enrollmentRepository
                .countByCourseCohortIdAndStatusAndActiveTrueAndFinalAcademicStatusIsNull(
                        cohortId, EnrollmentStatus.VALIDATED);
        if (missing > 0) {
            throw new CohortArchiveConflictException(
                    CohortArchiveConflictCodeDto.MISSING_FINAL_ACADEMIC_STATUS,
                    missing + " enrollment(s) have no final academic status");
        }
    }

    private void assertNoOpenChallengeAttempts(CourseCohort cohort) {
        long open = challengeAttemptsClient.countOpenAttempts(cohort.getId(), cohort.getOrganizationId());
        if (open > 0) {
            throw new CohortArchiveConflictException(
                    CohortArchiveConflictCodeDto.OPEN_CHALLENGE_ATTEMPTS,
                    open + " challenge attempt(s) are still open in Motor de Desafios");
        }
    }

    private void assertNoPendingLlmEvaluations(CourseCohort cohort) {
        PendingEvaluations pending = pendingEvaluationsClient.countPending(cohort.getId(), cohort.getOrganizationId());
        if (pending.pendingCount() > 0) {
            String since = pending.oldestPendingAt() == null
                    ? "" : ", the oldest since " + pending.oldestPendingAt();
            throw new CohortArchiveConflictException(
                    CohortArchiveConflictCodeDto.PENDING_LLM_EVALUATIONS,
                    pending.pendingCount() + " evaluation(s) are still waiting for a grade in llm-service" + since,
                    pending.pendingCount(), pending.oldestPendingAt());
        }
    }
}
