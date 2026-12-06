package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.CohortRetestRow;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatchPhase;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestPlan;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The retest state of the challenges of a cohort: a row with and without an open batch, the phase and progress of the
 * batch, the organization filter and the same 404 for a cohort the caller cannot see.
 */
class CohortRetestOverviewServiceTest {

    private static final String COHORT = "cohort-1";
    private static final String CALLER = "professor-1";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final ChallengeAccessPolicy policy = mock(ChallengeAccessPolicy.class);
    private final RetestChallenges access = mock(RetestChallenges.class);
    private final ChallengeRetestService retests = mock(ChallengeRetestService.class);
    private final RetestRepository batches = mock(RetestRepository.class);
    private final OrganizationAccess organization = mock(OrganizationAccess.class);
    private CohortRetestOverviewService service;
    private PracticalChallengeEntity first;
    private PracticalChallengeEntity second;

    @BeforeEach
    void wire() {
        service = new CohortRetestOverviewService(challenges, policy, access, retests, batches);
        first = PracticalChallengeEntity.builder().id("c1").organizationId(ORGANIZATION).build();
        second = PracticalChallengeEntity.builder().id("c2").organizationId(ORGANIZATION).build();
        when(policy.canViewCohort(COHORT, CALLER)).thenReturn(true);
        when(challenges.findAllByCourseCohortIdOrderByCreationDatetimeDesc(COHORT)).thenReturn(List.of(first, second));
        when(retests.planOf(first, List.of(), false)).thenReturn(new RetestPlan(2, 4, 4, 0, 0, Map.of()));
        when(retests.planOf(second, List.of(), false)).thenReturn(new RetestPlan(null, 0, 0, 0, 0, Map.of()));
        when(access.candidates(any())).thenReturn(List.of());
    }

    @Test
    void aChallengeWithAnOpenBatchShowsItsPhaseAndProgressAndOneWithoutShowsNone() {
        RetestBatch confirmed = batch("c1", Instant.parse("2026-11-20T12:00:00Z"));
        RetestBatch open = batch("c1", null);
        when(batches.findBatches("c1")).thenReturn(List.of(open, confirmed));
        when(batches.findBatches("c2")).thenReturn(List.of(batch("c2", NOW)));
        when(retests.viewOf(open)).thenReturn(new BatchView(open, List.of(),
                new RetestSummary(10, 2, 1, 7, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false)));

        List<CohortRetestRow> rows = service.overview(COHORT, CALLER);

        assertThat(rows).containsExactly(
                new CohortRetestRow("c1", 2, 4, open.batchId(), RetestBatchPhase.RUNNING, 7, 10),
                new CohortRetestRow("c2", null, 0, null, null, 0, 0));
        verify(retests).planOf(first, List.of(), false);
    }

    @Test
    void aBatchWaitingForTheAIOrReadyHasThePhaseOfItsCounts() {
        RetestBatch open = batch("c1", null);
        when(batches.findBatches("c1")).thenReturn(List.of(open));
        when(batches.findBatches("c2")).thenReturn(List.of());
        when(retests.viewOf(open)).thenReturn(new BatchView(open, List.of(),
                new RetestSummary(5, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 0, 0, false)));

        assertThat(service.overview(COHORT, CALLER).get(0).openBatchPhase()).isEqualTo(RetestBatchPhase.AWAITING_AI);

        when(retests.viewOf(open)).thenReturn(new BatchView(open, List.of(),
                new RetestSummary(5, 0, 0, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, true)));

        CohortRetestRow row = service.overview(COHORT, CALLER).get(0);
        assertThat(row.openBatchPhase()).isEqualTo(RetestBatchPhase.READY);
        assertThat(row.done()).isEqualTo(5);
    }

    @Test
    void aCohortTheCallerCannotSeeIsTheSame404AndReadsNothing() {
        when(policy.canViewCohort(COHORT, "stranger")).thenReturn(false);

        assertThatThrownBy(() -> service.overview(COHORT, "stranger"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);

        service.setOrganizationAccess(organization);
        when(organization.missingResource(any())).thenReturn(new ResourceNotFoundException());
        assertThatThrownBy(() -> service.overview(COHORT, "stranger")).isInstanceOf(ResourceNotFoundException.class);
        verify(challenges, never()).findAllByCourseCohortIdOrderByCreationDatetimeDesc(any());
    }

    @Test
    void inMultiOrganizationModeOnlyTheChallengesOfTheOrganizationOfTheCallerAreRead() {
        service.setOrganizationAccess(organization);
        when(organization.isMultiOrgMode()).thenReturn(true);
        when(organization.currentPersonOrganization()).thenReturn(ORGANIZATION);
        when(challenges.findAllByCourseCohortIdAndOrganizationIdOrderByCreationDatetimeDesc(COHORT, ORGANIZATION))
                .thenReturn(List.of(second));
        when(batches.findBatches("c2")).thenReturn(List.of());

        assertThat(service.overview(COHORT, CALLER)).extracting(CohortRetestRow::challengeId).containsExactly("c2");
        verify(challenges, never()).findAllByCourseCohortIdOrderByCreationDatetimeDesc(any());
    }

    private static RetestBatch batch(String challengeId, Instant confirmedAt) {
        return new RetestBatch(UUID.randomUUID(), ORGANIZATION, challengeId, "b".repeat(40), "reason", CALLER, NOW,
                "key-" + UUID.randomUUID(), "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED,
                confirmedAt == null ? null : CALLER, confirmedAt);
    }
}
