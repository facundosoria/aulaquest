package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.CohortRetestRow;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatchPhase;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestPlan;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The retest state of every practical challenge of a cohort in one read: how many submissions each one would bring to
 * its newest published revision and how far its open batch got. A cohort the caller does not teach, and one of another
 * organization, answer the same not-found as a cohort that does not exist.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortRetestOverviewService {

    /** Challenges of the cohort. */
    private final PracticalChallengeJpaRepository challenges;

    /** The access rule of a practical challenge. */
    private final ChallengeAccessPolicy accessPolicy;

    /** Candidates of each challenge. */
    private final RetestChallenges access;

    /** Counts and views of the batches. */
    private final ChallengeRetestService retests;

    /** Persistence of the batches. */
    private final RetestRepository batches;

    /** Organization guard, optional only in isolated unit tests. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires the organization guard.
     * @param organization the guard
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess organization) {
        this.organizationAccess = organization;
    }

    /**
     * Reads the retest state of the challenges of a cohort, the newest challenge first.
     * @param cohortId the cohort
     * @param callerId the person who asks, who must teach the cohort
     * @return one row per practical challenge of the cohort
     * @throws RuntimeException the not-found answer when the caller cannot see the cohort
     */
    public List<CohortRetestRow> overview(String cohortId, String callerId) {
        if (!accessPolicy.canViewCohort(cohortId, callerId)) {
            PracticalChallengeNotFoundException missing = new PracticalChallengeNotFoundException(cohortId);
            throw organizationAccess == null ? missing : organizationAccess.missingResource(missing);
        }
        List<PracticalChallengeEntity> ofCohort = organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? challenges.findAllByCourseCohortIdAndOrganizationIdOrderByCreationDatetimeDesc(
                        cohortId, organizationAccess.currentPersonOrganization())
                : challenges.findAllByCourseCohortIdOrderByCreationDatetimeDesc(cohortId);
        return ofCohort.stream().map(this::rowOf).toList();
    }

    private CohortRetestRow rowOf(PracticalChallengeEntity challenge) {
        RetestPlan plan = retests.planOf(challenge, access.candidates(challenge), false);
        RetestBatch open = batches.findBatches(challenge.getId()).stream()
                .filter(batch -> !batch.isConfirmed()).findFirst().orElse(null);
        if (open == null) {
            return new CohortRetestRow(challenge.getId(), plan.publishedRevision(), plan.outdated(), null, null, 0, 0);
        }
        RetestSummary summary = retests.viewOf(open).summary();
        return new CohortRetestRow(challenge.getId(), plan.publishedRevision(), plan.outdated(), open.batchId(),
                RetestBatchPhase.of(summary), summary.total() - summary.waiting() - summary.running(),
                summary.total());
    }
}
