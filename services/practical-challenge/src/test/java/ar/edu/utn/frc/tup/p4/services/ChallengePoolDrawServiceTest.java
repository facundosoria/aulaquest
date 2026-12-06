package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengePoolDrawKey;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengePoolDrawJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChallengePoolDrawServiceTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String STUDENT_ID = "student-1";
    private static final String MOTOR_ID = "pool-base";
    private static final String COHORT_ID = "cohort-1";
    private static final String TYPE_ID = "java-algorithms-v1";
    private static final String BUG_FIXING_TYPE_ID = "java-bug-fixing-v1";
    private static final String REFACTORING_TYPE_ID = "java-refactoring-v1";
    private static final String INLINE_TYPE_ID = "java-code-completion-v1";

    private PracticalChallengeJpaRepository challenges;
    private AttemptJpaRepository attempts;
    private ChallengePoolDrawJpaRepository draws;
    private WorkspaceService workspace;
    private ObjectProvider<WorkspaceService> workspaces;
    private BugFixBaselineService bugFix;
    private ObjectProvider<BugFixBaselineService> bugFixes;
    private RefactoringBaselineService refactoring;
    private ObjectProvider<RefactoringBaselineService> refactorings;
    private PracticalChallengeEntity base;
    private PracticalChallengeEntity variantA;
    private PracticalChallengeEntity variantB;
    private PracticalChallengeEntity variantC;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        challenges = mock(PracticalChallengeJpaRepository.class);
        attempts = mock(AttemptJpaRepository.class);
        draws = mock(ChallengePoolDrawJpaRepository.class);
        workspace = mock(WorkspaceService.class);
        workspaces = mock(ObjectProvider.class);
        when(workspaces.getObject()).thenReturn(workspace);
        when(workspace.isContentComplete(any())).thenReturn(true);
        bugFix = mock(BugFixBaselineService.class);
        bugFixes = mock(ObjectProvider.class);
        when(bugFixes.getIfAvailable()).thenReturn(bugFix);
        refactoring = mock(RefactoringBaselineService.class);
        refactorings = mock(ObjectProvider.class);
        when(refactorings.getIfAvailable()).thenReturn(refactoring);
        base = row(MOTOR_ID, null, COHORT_ID, TYPE_ID);
        variantA = row("variant-a", MOTOR_ID, COHORT_ID, TYPE_ID);
        variantB = row("variant-b", MOTOR_ID, COHORT_ID, TYPE_ID);
        variantC = row("variant-c", MOTOR_ID, COHORT_ID, TYPE_ID);
        when(challenges.findByIdForUpdate(MOTOR_ID)).thenReturn(Optional.of(base));
        when(attempts.findAttemptedChallengeIds(any(), anyCollection(), any())).thenReturn(List.of());
        givenDrawCounts();
    }

    @Test
    void singleRowIsReturnedWithoutRandomness() {
        RandomGenerator random = mock(RandomGenerator.class);
        givenCandidates(base);

        ChallengePoolDrawService.Draw draw = service(random).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(base);
        assertThat(draw.motorChallengeId()).isEqualTo(MOTOR_ID);
        assertThat(draw.poolRevision()).isNull();
        verifyNoInteractions(random);
        verify(challenges, never()).findByIdForUpdate(any());
        verify(workspace, never()).isContentComplete(any());
        verify(draws, never()).save(any());
    }

    @Test
    void checksContentBeforeLockingPoolBase() {
        givenCandidates(variantA, variantB);

        service(new Random(11)).draw(base, STUDENT_ID);

        var order = inOrder(workspace, challenges);
        order.verify(workspace, times(2)).isContentComplete(any());
        order.verify(challenges).findByIdForUpdate(MOTOR_ID);
    }

    @Test
    void noEligibleRowReturnsTheBaseWithoutADraw() {
        givenCandidates();

        ChallengePoolDrawService.Draw draw = service(new Random(1)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(base);
        assertThat(draw.poolRevision()).isNull();
        verify(attempts, never()).findAttemptedChallengeIds(any(), anyCollection(), any());
    }

    @Test
    void twoEligibleVariantsPicksOneAndRecordsTheRevision() {
        givenCandidates(variantB, variantA);

        ChallengePoolDrawService.Draw draw = service(new Random(1)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isIn(variantA, variantB);
        assertThat(draw.motorChallengeId()).isEqualTo(MOTOR_ID);
        assertThat(draw.poolRevision()).isEqualTo("variant-a,variant-b");
    }

    @Test
    void excludesVariantsTheStudentAlreadyAttempted() {
        givenCandidates(variantA, variantB, variantC);
        when(attempts.findAttemptedChallengeIds(eq(STUDENT_ID), anyCollection(), eq(ProvisioningStatus.FAILED)))
                .thenReturn(List.of("variant-a"));

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isIn(variantB, variantC);
        }
    }

    @Test
    void drawsAmongAllVariantsWhenTheStudentSawEveryOne() {
        givenCandidates(variantA, variantB);
        when(attempts.findAttemptedChallengeIds(eq(STUDENT_ID), anyCollection(), eq(ProvisioningStatus.FAILED)))
                .thenReturn(List.of("variant-a", "variant-b"));

        ChallengePoolDrawService.Draw draw = service(new Random(3)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isIn(variantA, variantB);
        assertThat(draw.poolRevision()).isEqualTo("variant-a,variant-b");
    }

    @Test
    void seenLookupLeavesFailedAttemptsOut() {
        // The repository query excludes FAILED attempts, so a student whose only attempt failed sees no
        // variant as attempted and the draw keeps the whole pool.
        givenCandidates(variantA, variantB);

        service(new Random(5)).draw(base, STUDENT_ID);

        verify(attempts).findAttemptedChallengeIds(eq(STUDENT_ID), eq(List.of("variant-a", "variant-b")),
                eq(ProvisioningStatus.FAILED));
    }

    @Test
    void candidatesUseTheCohortAndTypeOfTheLockedBase() {
        givenCandidates(variantA, variantB);

        service(new Random(2)).draw(base, STUDENT_ID);

        verify(challenges).findByIdForUpdate(MOTOR_ID);
        verify(challenges, times(2)).findPoolCandidates(MOTOR_ID, COHORT_ID, TYPE_ID,
                ProvisioningStatus.READY, ORGANIZATION_ID);
    }

    @Test
    void aVariantRequestedByItsOwnRowIdIsNotDrawn() {
        RandomGenerator random = mock(RandomGenerator.class);

        ChallengePoolDrawService.Draw draw = service(random).draw(variantA, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantA);
        assertThat(draw.motorChallengeId()).isEqualTo(MOTOR_ID);
        assertThat(draw.poolRevision()).isNull();
        verifyNoInteractions(random);
        verify(challenges, never()).findByIdForUpdate(any());
    }

    @Test
    void aSokobanChallengeIsNotDrawn() {
        PracticalChallengeEntity sokoban = row("sokoban-base", null, COHORT_ID, "java-sokoban-code-gates-v1");
        RandomGenerator random = mock(RandomGenerator.class);

        ChallengePoolDrawService.Draw draw = service(random).draw(sokoban, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(sokoban);
        assertThat(draw.poolRevision()).isNull();
        verifyNoInteractions(random);
        verify(challenges, never()).findPoolCandidates(any(), any(), any(), any(), any());
    }

    @Test
    void anIncompleteVariantIsNeverDrawn() {
        givenCandidates(variantA, variantB);
        givenIncomplete(variantB);

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantA);
            assertThat(draw.poolRevision()).isEqualTo("variant-a,variant-b");
        }
    }

    @Test
    void anIncompletePoolBaseIsNeverDrawn() {
        givenCandidates(base, variantA);
        givenIncomplete(base);

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantA);
        }
    }

    @Test
    void poolRevisionListsEveryReadyRowEvenWhenIncomplete() {
        givenCandidates(variantA, variantB, variantC);
        givenIncomplete(variantC);

        ChallengePoolDrawService.Draw draw = service(new Random(4)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isIn(variantA, variantB);
        assertThat(draw.poolRevision()).isEqualTo("variant-a,variant-b,variant-c");
    }

    @Test
    void allCandidatesAreCheckedForContentBeforeThePoolLock() {
        givenCandidates(variantA, variantB);

        service(new Random(6)).draw(base, STUDENT_ID);

        verify(workspace, times(2)).isContentComplete(any());
    }

    @Test
    void aCompleteAttemptedVariantBeatsAnIncompleteUnattemptedOne() {
        givenCandidates(variantA, variantB);
        givenIncomplete(variantB);
        when(attempts.findAttemptedChallengeIds(eq(STUDENT_ID), anyCollection(), eq(ProvisioningStatus.FAILED)))
                .thenReturn(List.of("variant-a"));

        ChallengePoolDrawService.Draw draw = service(new Random(7)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantA);
    }

    @Test
    void whenNoCandidateIsCompleteTheRequestedRowIsReturnedWithoutADraw() {
        givenCandidates(variantA, variantB);
        givenIncomplete(variantA, variantB);

        ChallengePoolDrawService.Draw draw = service(new Random(1)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(base);
        assertThat(draw.motorChallengeId()).isEqualTo(MOTOR_ID);
        assertThat(draw.poolRevision()).isNull();
        verify(draws, never()).save(any());
    }

    @Test
    void theLeastDrawnVariantComesFirst() {
        givenCandidates(variantA, variantB);
        givenDrawCounts(new Object[] {"variant-a", 3L}, new Object[] {"variant-b", 2L});

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantB);
        }
    }

    @Test
    void aTieInDrawCountIsDecidedByTheRandomSource() {
        givenCandidates(variantA, variantB);
        givenDrawCounts(new Object[] {"variant-a", 2L}, new Object[] {"variant-b", 2L});
        RandomGenerator swapping = mock(RandomGenerator.class);
        when(swapping.nextInt(2)).thenReturn(0);
        RandomGenerator keeping = mock(RandomGenerator.class);
        when(keeping.nextInt(2)).thenReturn(1);

        assertThat(service(swapping).draw(base, STUDENT_ID).variant()).isSameAs(variantB);
        assertThat(service(keeping).draw(base, STUDENT_ID).variant()).isSameAs(variantA);
    }

    @Test
    void anUnseenVariantWithAHighCountBeatsASeenVariantWithALowCount() {
        givenCandidates(variantA, variantB);
        givenDrawCounts(new Object[] {"variant-a", 0L}, new Object[] {"variant-b", 5L});
        when(attempts.findAttemptedChallengeIds(eq(STUDENT_ID), anyCollection(), eq(ProvisioningStatus.FAILED)))
                .thenReturn(List.of("variant-a"));

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantB);
        }
    }

    @Test
    void theLeastDrawnVariantIsSkippedWhenIncompleteAndTheNextIsChosen() {
        givenCandidates(variantA, variantB);
        givenDrawCounts(new Object[] {"variant-a", 0L}, new Object[] {"variant-b", 3L});
        givenIncomplete(variantA);

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantB);
        }
    }

    @Test
    void theDrawIsRecordedForTheStudentUnderThePoolMotorId() {
        givenCandidates(variantA, variantB);
        givenDrawCounts(new Object[] {"variant-a", 3L}, new Object[] {"variant-b", 2L});

        service(new Random(8)).draw(base, STUDENT_ID);

        ArgumentCaptor<ChallengePoolDrawEntity> recorded = ArgumentCaptor.forClass(ChallengePoolDrawEntity.class);
        verify(draws).save(recorded.capture());
        assertThat(recorded.getValue().getKey()).isEqualTo(new ChallengePoolDrawKey("variant-b", STUDENT_ID));
        assertThat(recorded.getValue().getMotorChallengeId()).isEqualTo(MOTOR_ID);
        assertThat(recorded.getValue().getDrawnAt()).isNotNull();
    }

    @Test
    void anExistingDrawIsNotRecordedAgain() {
        givenCandidates(variantA, variantB);
        when(draws.existsByKeyVariantIdAndKeyStudentId(anyString(), eq(STUDENT_ID))).thenReturn(true);

        ChallengePoolDrawService.Draw draw = service(new Random(9)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isIn(variantA, variantB);
        verify(draws, never()).save(any());
    }

    @Test
    void withoutAStudentNothingIsRecorded() {
        givenCandidates(variantA, variantB);

        ChallengePoolDrawService.Draw draw = service(new Random(10)).draw(base, null);

        assertThat(draw.variant()).isIn(variantA, variantB);
        assertThat(draw.poolRevision()).isEqualTo("variant-a,variant-b");
        verify(draws, never()).existsByKeyVariantIdAndKeyStudentId(any(), any());
        verify(draws, never()).save(any());
    }

    @Test
    void aBugFixVariantWithoutAReadyBaselineIsSkipped() {
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant, variantB);
        when(bugFix.hasRun("bug-fix-variant")).thenReturn(true);

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantB);
        }
        verify(bugFix, never()).requestFor(any());
    }

    @Test
    void aBugFixVariantWithAReadyBaselineIsStillDrawn() {
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant);
        when(bugFix.isReady(bugFixVariant)).thenReturn(true);

        ChallengePoolDrawService.Draw draw = service(new Random(1)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(bugFixVariant);
        assertThat(draw.poolRevision()).isEqualTo("bug-fix-variant");
    }

    @Test
    void aRefactoringVariantWithoutAReadyBaselineIsSkipped() {
        PracticalChallengeEntity refactoringVariant = row("refactoring-variant", MOTOR_ID, COHORT_ID,
                REFACTORING_TYPE_ID);
        givenCandidates(refactoringVariant, variantB);
        when(refactoring.hasRun("refactoring-variant")).thenReturn(true);

        for (long seed = 0; seed < 20; seed++) {
            ChallengePoolDrawService.Draw draw = service(new Random(seed)).draw(base, STUDENT_ID);
            assertThat(draw.variant()).isSameAs(variantB);
        }
        verify(refactoring, never()).requestFor(any());
    }

    @Test
    void aBugFixVariantWithNoBaselineRowAtAllIsSkippedAndItsBaselineRequestedAgain() {
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant, variantB);

        ChallengePoolDrawService.Draw draw = service(new Random(2)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantB);
        verify(bugFix).requestFor("bug-fix-variant");
    }

    @Test
    void insideATransactionTheRequestWaitsForTheCommit() {
        TransactionSynchronizationManager.initSynchronization();
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant, variantB);

        ChallengePoolDrawService.Draw draw = service(new Random(2)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantB);
        verify(bugFix, never()).requestFor(any());
        commit();
        verify(bugFix).requestFor("bug-fix-variant");
    }

    @Test
    void aFailingRequestAfterCommitIsSwallowed() {
        TransactionSynchronizationManager.initSynchronization();
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant, variantB);
        doThrow(new IllegalStateException("broker down")).when(bugFix).requestFor("bug-fix-variant");
        ChallengePoolDrawService.Draw draw = service(new Random(2)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantB);
        assertThatCode(() -> commit()).doesNotThrowAnyException();
    }

    @Test
    void aRefactoringVariantWithNoBaselineRowAtAllIsRequestedAgain() {
        PracticalChallengeEntity refactoringVariant = row("refactoring-variant", MOTOR_ID, COHORT_ID,
                REFACTORING_TYPE_ID);
        givenCandidates(refactoringVariant, variantB);

        ChallengePoolDrawService.Draw draw = service(new Random(2)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantB);
        verify(refactoring).requestFor("refactoring-variant");
    }

    @Test
    void aFailingRequestNeverFailsTheDraw() {
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant, variantB);
        doThrow(new IllegalStateException("broker down")).when(bugFix).requestFor("bug-fix-variant");

        ChallengePoolDrawService.Draw draw = service(new Random(3)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(variantB);
        assertThat(draw.poolRevision()).isEqualTo("bug-fix-variant,variant-b");
    }

    @Test
    void anInlineTypeIsNeverSkippedForItsBaseline() {
        PracticalChallengeEntity inline = row("inline-variant", MOTOR_ID, COHORT_ID, INLINE_TYPE_ID);
        givenCandidates(inline);

        ChallengePoolDrawService.Draw draw = service(new Random(4)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(inline);
        verify(bugFix, never()).isReady(any());
        verify(refactoring, never()).isReady(any());
        verify(bugFix, never()).requestFor(any());
        verify(refactoring, never()).requestFor(any());
    }

    @Test
    void whenNoBaselineIsReadyTheRequestedRowIsReturnedWithoutADraw() {
        PracticalChallengeEntity bugFixVariant = row("bug-fix-variant", MOTOR_ID, COHORT_ID, BUG_FIXING_TYPE_ID);
        givenCandidates(bugFixVariant);
        when(bugFix.hasRun("bug-fix-variant")).thenReturn(true);

        ChallengePoolDrawService.Draw draw = service(new Random(5)).draw(base, STUDENT_ID);

        assertThat(draw.variant()).isSameAs(base);
        assertThat(draw.poolRevision()).isNull();
        verify(draws, never()).save(any());
    }

    @AfterEach
    void clearSynchronizations() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /** Runs the after-commit callbacks registered by the draw, as a commit would. */
    private static void commit() {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
    }

    private void givenIncomplete(PracticalChallengeEntity... rows) {
        for (PracticalChallengeEntity row : rows) {
            when(workspace.isContentComplete(row.getId())).thenReturn(false);
        }
    }

    private void givenCandidates(PracticalChallengeEntity... candidates) {
        when(challenges.findPoolCandidates(MOTOR_ID, COHORT_ID, TYPE_ID, ProvisioningStatus.READY, ORGANIZATION_ID))
                .thenReturn(List.of(candidates));
    }

    private void givenDrawCounts(Object[]... counts) {
        when(draws.countByVariantIds(anyCollection())).thenReturn(List.of(counts));
    }

    private ChallengePoolDrawService service(RandomGenerator random) {
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new ChallengePoolDrawService(challenges, attempts, draws, workspaces, bugFixes, refactorings,
                transactionManager, random);
    }

    private static PracticalChallengeEntity row(String id, String motorId, String cohortId, String typeId) {
        return PracticalChallengeEntity.builder()
                .id(id)
                .organizationId(ORGANIZATION_ID)
                .challengeId(motorId)
                .courseCohortId(cohortId)
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build())
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }
}
