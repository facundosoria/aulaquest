package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringBaselineServiceStateTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    /** Public composition of a challenge whose backend runs as a web service. */
    private static final String COMPOSITION = """
            {"composition_version":2,"catalog_version":1,"components":[{"id":"api","technology_id":"java","runtime_ref":"java21","function":"BACKEND","mode":"HTTP_SERVICE","root":".","tasks":[],"depends_on":[],"tests":[],"stack_id":"spring-boot"}]}
            """;

    @Mock
    private RefactoringBaselineRepository baselines;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private ObjectProvider<RefactoringBaselineRunner> runners;
    @Mock
    private WorkspaceService workspace;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private PlatformTransactionManager transactionManager;

    private RefactoringBaselineService service;

    @BeforeEach
    void setUp() {
        service = new RefactoringBaselineService(baselines, challenges, runners, workspace,
                new RefactoringAnalyzer(new StaticAnalyzerRegistry()), events, transactionManager,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
    }

    @Test
    void theRunnerIsToldTheWebStackOfTheChallenge() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        RefactoringBaselineRunner runner = mock(RefactoringBaselineRunner.class);
        when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(1);
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).stackId("spring-boot").build()));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(ar.edu.utn.frc.tup.p4.refactoring.application.BaselineHandoff
                .inFlight("execution-1"));

        service.dispatch(baseline.getId().toString());

        var run = org.mockito.ArgumentCaptor.forClass(BaselineRun.class);
        verify(runner).start(run.capture());
        assertThat(run.getValue().getChallengeStackId()).isEqualTo("spring-boot");
    }

    @Test
    void theStoredCommitsGiveTheCompositionOfTheRun() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        RefactoringBaselineRunner runner = mock(RefactoringBaselineRunner.class);
        when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(1);
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).stackId("spring-boot").build()));
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("execution-1"));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE,
                        List.of(new WorkspaceFile(CompositionDocument.PATH, COMPOSITION)), List.of(), null));

        service.dispatch(baseline.getId().toString());

        var run = org.mockito.ArgumentCaptor.forClass(BaselineRun.class);
        verify(runner).start(run.capture());
        assertThat(run.getValue().getComposition()).isNotNull();
        assertThat(run.getValue().getComposition().components())
                .extracting(CompositionDocument.Component::stackId).containsExactly("spring-boot");
    }

    @Test
    void aLegacyStackTreeIsDispatchedAsAComponentsLayout() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        RefactoringBaselineRunner runner = mock(RefactoringBaselineRunner.class);
        when(baselines.findById(baseline.getId())).thenReturn(Optional.of(baseline));
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(1);
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).stackId("spring-boot").componentsLayout(false).build()));
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("execution-1"));
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE,
                        List.of(new WorkspaceFile("components/api/pom.xml", "<project/>")), List.of(), null));

        service.dispatch(baseline.getId().toString());

        var run = org.mockito.ArgumentCaptor.forClass(BaselineRun.class);
        verify(runner).start(run.capture());
        assertThat(run.getValue().isComponentsLayout()).isTrue();
    }

    @Test
    void aTemplateWithoutARegressionSuiteIsInvalidEvenWhenTheGradingFilesExist() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE,
                        List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")),
                        List.of(new WorkspaceFile("tests/grading.yml", "grading"),
                                new WorkspaceFile("tests/refactoring.yml", "policy")),
                        null));
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.requestFor(CHALLENGE_ID);

        var saved = org.mockito.ArgumentCaptor.forClass(RefactoringBaselineEntity.class);
        verify(baselines).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getValue().getReason())
                .isEqualTo(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.NO_TESTS);
    }

    @Test
    void aRegressionTestOnlyOnMainIsInvalidAndAnEarlierReadyRunIsNotReused() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE,
                        List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                                new WorkspaceFile("src/test/java/ar/edu/utn/visible/hidden/RegressionTest.java",
                                        "class RegressionTest {}")),
                        List.of(new WorkspaceFile("tests/grading.yml", "grading"),
                                new WorkspaceFile("tests/refactoring.yml", "policy")),
                        null));
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                any(), any(), any());
        var saved = org.mockito.ArgumentCaptor.forClass(RefactoringBaselineEntity.class);
        verify(baselines).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getValue().getReason())
                .isEqualTo(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.NO_TESTS);
    }

    @Test
    void aComponentCopiedIntoTheTestsBranchIsNotARegressionSuite() {
        PracticalChallengeEntity stack = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .versionCommitSha(TEMPLATE).testsVersionCommitSha(TESTS).stackId("spring-boot")
                .componentsLayout(true)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
        List<WorkspaceFile> main = List.of(new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"));
        List<WorkspaceFile> testsBranch = new java.util.ArrayList<>(main);
        testsBranch.add(new WorkspaceFile("tests/grading.yml", "grading"));
        testsBranch.add(new WorkspaceFile("tests/refactoring.yml", "policy"));
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(stack));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE, main, testsBranch, null));
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.requestFor(CHALLENGE_ID);

        var saved = org.mockito.ArgumentCaptor.forClass(RefactoringBaselineEntity.class);
        verify(baselines).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(saved.getValue().getReason())
                .isEqualTo(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.NO_TESTS);
    }

    @Test
    void aReadyRunIsReusedWhenTheTestsBranchCarriesTheRegressionSuite() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.recordStyleChecks(StyleCheck.defaults());
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.empty());
        when(workspace.readInlineTemplate(CHALLENGE_ID, TEMPLATE, TESTS))
                .thenReturn(new InlineTemplateSnapshot(TEMPLATE,
                        List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")),
                        List.of(new WorkspaceFile("tests/grading.yml", "grading"),
                                new WorkspaceFile("tests/refactoring.yml", "policy"),
                                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RegressionTest.java",
                                        "class RegressionTest {}")),
                        null));
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                any(), any(), any())).thenReturn(Optional.of(ready));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).save(any());
    }

    @Test
    void aSecondSaveForTheSameCommitsDoesNotRequestAnotherRun() {
        RefactoringBaselineEntity last = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        last.complete(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.invalid("x"), Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(last));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).save(any());
    }

    @Test
    void aWeightOnlyRubricChangeKeepsTheReadyBaselineAndRunsNothingAgain() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.recordStyleChecks(StyleCheck.defaults());
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(ready));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).save(any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void aStyleCheckChangeDoesNotKeepTheReadyBaselineSoAnotherRunIsRequested() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.recordStyleChecks(Set.of(StyleCheck.LONG_METHOD));
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(ready));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, org.mockito.Mockito.atLeastOnce()).save(any());
    }

    @Test
    void aLegacyTemplateWithoutCertificateUsesTheVersionCommit() {
        RefactoringBaselineEntity last = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        last.complete(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.invalid("x"), Instant.now());
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge()));
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(last));

        service.requestFor(CHALLENGE_ID);

        verify(baselines).findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS);
        verify(baselines, never()).save(any());
    }

    @Test
    void aReadyBaselineAllowsTheAttempt() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(ready));

        assertThat(service.requireReady(challenge()).getStatus()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void aPendingBaselineRefusesTheAttempt() {
        RefactoringBaselineEntity pending = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.requireReady(challenge()))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("PENDING");
    }

    @Test
    void aNewerInvalidRunRevokesAnOlderReadyOne() {
        RefactoringBaselineEntity invalid = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        invalid.complete(ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome.invalid("tests failed"),
                Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(invalid));

        assertThatThrownBy(() -> service.requireReady(challenge()))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("INVALID");
    }

    @Test
    void isReadyAnswersTheRequireReadyRuleWithoutThrowing() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        RefactoringBaselineEntity pending = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(ready), Optional.of(pending),
                Optional.empty());

        assertThat(service.isReady(challenge())).isTrue();
        assertThat(service.isReady(challenge())).isFalse();
        assertThat(service.isReady(challenge())).isFalse();
    }

    @Test
    void readinessUsesTheSourceIdentityWhenTheTemplateCommitMoves() {
        String sourceHash = "d".repeat(64);
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        PracticalChallengeEntity changed = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .versionCommitSha("c".repeat(40)).testsVersionCommitSha(TESTS)
                .refactoringSourceHash(sourceHash)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
        when(baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, sourceHash, TESTS)).thenReturn(Optional.of(ready));

        assertThat(service.isReady(changed)).isTrue();
        assertThatCode(() -> service.requireReady(changed)).doesNotThrowAnyException();
    }

    @Test
    void isReadyPassesAnotherTypeWithoutLookingAtTheRuns() {
        PracticalChallengeEntity other = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build()).build();

        assertThat(service.isReady(other)).isTrue();
        verifyNoInteractions(baselines);
    }

    @Test
    void hasRunTellsWhetherAnyRunWasRequested() {
        RefactoringBaselineEntity pending = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.empty(), Optional.of(pending));

        assertThat(service.hasRun(CHALLENGE_ID)).isFalse();
        assertThat(service.hasRun(CHALLENGE_ID)).isTrue();
}

    @Test
    void aChangedRubricDoesNotReuseAReadyBaselineWithOtherStyleChecks() {
        RefactoringBaselineEntity ready = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                Instant.now());
        ready.recordStyleChecks(Set.of(StyleCheck.LONG_METHOD));
        ready.complete(new ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome(BaselineStatus.READY,
                java.util.List.of(), java.util.List.of("T#a"), null, null), Instant.now());
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE, TESTS)).thenReturn(Optional.of(ready));

        assertThatThrownBy(() -> service.requireReady(challenge()))
                .isInstanceOf(RefactoringBaselineException.class)
                .hasMessageContaining("rubric");
    }

    @Test
    void aStarterWithoutAHashDoesNotBorrowAnotherCommitBaseline() {
        PracticalChallengeEntity changed = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .versionCommitSha("c".repeat(40)).testsVersionCommitSha(TESTS)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                CHALLENGE_ID, changed.getVersionCommitSha(), TESTS)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.requireReady(changed))
                .isInstanceOf(RefactoringBaselineException.class);
    }

    private static PracticalChallengeEntity challenge() {
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).versionCommitSha(TEMPLATE)
                .testsVersionCommitSha(TESTS)
                .challengeType(ChallengeTypeEntity.builder().id("java-refactoring-v1").build()).build();
    }
}
