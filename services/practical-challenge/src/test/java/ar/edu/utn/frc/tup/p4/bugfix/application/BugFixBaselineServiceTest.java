package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BugFixBaselineServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";

    private static final String OWNER = "professor-1";

    private static final String TEMPLATE_SHA = "a".repeat(40);

    private static final String TESTS_SHA = "b".repeat(40);

    private static final String BUG_FIXING = "java-bug-fixing-v1";
    private static final String COHORT = "cohort-1";
    private static final String CO_TEACHER = "professor-2";
    private static final String READ_ONLY = "professor-3";

    @Mock
    private BugFixBaselineRepository baselines;

    @Mock
    private PracticalChallengeJpaRepository challenges;

    @Mock
    private ObjectProvider<BugFixBaselineRunner> runners;

    @Mock
    private BugFixBaselineRunner runner;

    @Mock
    private ApplicationEventPublisher events;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private TeachingMembershipPort membership;

    private BugFixBaselineService service;

    @BeforeEach
    void setUp() {
        service = new BugFixBaselineService(baselines, challenges, runners, events, transactionManager,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(membership)), null);
    }

    @Test
    void requestsARunForTheNewCommitsOfABugFixingTemplate() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.requestFor(CHALLENGE_ID);

        ArgumentCaptor<BugFixBaselineEntity> saved = ArgumentCaptor.forClass(BugFixBaselineEntity.class);
        verify(baselines).save(saved.capture());
        assertThat(saved.getValue().getTemplateCommitSha()).isEqualTo(TEMPLATE_SHA);
        assertThat(saved.getValue().getTestsCommitSha()).isEqualTo(TESTS_SHA);
        assertThat(saved.getValue().isPending()).isTrue();
        verify(events).publishEvent(new BugFixBaselineRequested(saved.getValue().getId().toString()));
    }

    @Test
    void requestsNothingForAnotherTypeOrAnUnsavedTemplate() {
        when(challenges.findByIdWithType("other")).thenReturn(Optional.of(
                challenge("java-algorithms-auto-tests-v1", TEMPLATE_SHA)));
        when(challenges.findByIdWithType("unsaved")).thenReturn(Optional.of(challenge(BUG_FIXING, null)));
        when(challenges.findByIdWithType("missing")).thenReturn(Optional.empty());

        service.requestFor("other");
        service.requestFor("unsaved");
        service.requestFor("missing");

        verify(baselines, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void requestsNothingWhenTheLastRunIsForTheSameCommits() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.READY)));

        service.requestFor(CHALLENGE_ID);

        verify(baselines, never()).save(any());
    }

    @Test
    void requestsAgainWhenTheLastRunFailedOrWasForOtherCommits() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.FAILED)))
                .thenReturn(Optional.of(baseline("c".repeat(40), BaselineStatus.READY)));

        service.requestFor(CHALLENGE_ID);
        service.requestFor(CHALLENGE_ID);

        verify(baselines, org.mockito.Mockito.times(2)).save(any());
    }

    @Test
    void rerunsForTheOwner() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(baselines.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        BugFixBaselineView view = service.rerun(CHALLENGE_ID, OWNER);

        assertThat(view.getStatus()).isEqualTo(BaselineStatus.PENDING);
        assertThat(view.getTemplateCommitSha()).isEqualTo(TEMPLATE_SHA);
        verify(events).publishEvent(any(BugFixBaselineRequested.class));
    }

    @Test
    void refusesToRerunAnUnsavedTemplate() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, null)));

        assertRefused(() -> service.rerun(CHALLENGE_ID, OWNER), HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_BUG_FIX_TEMPLATE_NOT_SAVED);
    }

    @Test
    void refusesAStrangerAnotherTypeAndAMissingChallenge() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(challenges.findByIdWithType("other")).thenReturn(Optional.of(
                challenge("java-algorithms-auto-tests-v1", TEMPLATE_SHA)));

        assertThatThrownBy(() -> service.latest(CHALLENGE_ID, "stranger"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertRefused(() -> service.latest("other", OWNER), HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_NOT_BUG_FIXING_CHALLENGE);
        assertThatThrownBy(() -> service.latest("missing", OWNER))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aCohortTeacherReadsTheBaselineButOnlyAnEditorRunsIt() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge()));
        teach(CO_TEACHER, TeachingRole.PROFESSOR);
        teach(READ_ONLY, TeachingRole.PROFESSOR_READ_ONLY);

        assertThat(catchThrowable(() -> service.latest(CHALLENGE_ID, CO_TEACHER))).isNotInstanceOfAny(
                PracticalChallengeNotFoundException.class, PracticalChallengeEditForbiddenException.class);
        assertThat(catchThrowable(() -> service.latest(CHALLENGE_ID, READ_ONLY))).isNotInstanceOfAny(
                PracticalChallengeNotFoundException.class, PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.rerun(CHALLENGE_ID, READ_ONLY))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
    }

    @Test
    void aCohortTeacherWhoLeavesTheCohortLosesAccess() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(cohortChallenge()));
        when(membership.teachingMembershipOf(COHORT, OWNER)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.latest(CHALLENGE_ID, OWNER))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    private PracticalChallengeEntity cohortChallenge() {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).userCreatorId(OWNER).courseCohortId(COHORT)
                .repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha(TEMPLATE_SHA).testsVersionCommitSha(TESTS_SHA)
                .challengeType(ChallengeTypeEntity.builder().id(BUG_FIXING).profile(profile).build()).build();
    }

    private void teach(String teacherId, TeachingRole role) {
        when(membership.teachingMembershipOf(COHORT, teacherId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, teacherId, role)));
    }

    
    @Test
    void readsTheLastRunOrAnswersNotFound() {
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.READY)))
                .thenReturn(Optional.empty());

        assertThat(service.latest(CHALLENGE_ID, OWNER).getFailingTests()).containsExactly("T#divides");
        assertRefused(() -> service.latest(CHALLENGE_ID, OWNER), HttpStatus.NOT_FOUND,
                PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND);
    }

    @Test
    void letsAttemptsStartOnlyWithAReadyRunForTheCurrentCommits() {
        PracticalChallengeEntity challenge = challenge(BUG_FIXING, TEMPLATE_SHA);
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, BaselineStatus.READY))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.READY)), Optional.empty());
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.PENDING)))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.INVALID)))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.FAILED)));

        assertThatCode(() -> service.requireReady(challenge)).doesNotThrowAnyException();
        for (String detail : List.of("run it again", "still running", "detects the bug", "run it again")) {
            assertThatThrownBy(() -> service.requireReady(challenge)).isInstanceOf(BugFixBaselineException.class)
                    .hasMessageContaining(detail)
                    .extracting(failure -> ((BugFixBaselineException) failure).getCode())
                    .isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY);
        }
    }

    @Test
    void aRerunOfTheSameCommitsDoesNotHideTheirReadyRun() {
        BugFixBaselineEntity ready = baseline(TEMPLATE_SHA, BaselineStatus.READY);
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, BaselineStatus.READY)).thenReturn(Optional.of(ready));

        BugFixBaselineView view = service.requireReady(challenge(BUG_FIXING, TEMPLATE_SHA));

        assertThat(view.getBaselineId()).isEqualTo(ready.getId().toString());
        verify(baselines, never()).findFirstByChallengeIdOrderByRequestedAtDesc(any());
    }

    @Test
    void refusesToStartAgainstAReadyBaselineForOlderCommits() {
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(baseline("c".repeat(40), BaselineStatus.READY)));

        assertRefused(() -> service.requireReady(challenge(BUG_FIXING, TEMPLATE_SHA)), HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY);
    }

    @Test
    void neverGatesAnotherType() {
        service.requireReady(challenge("java-algorithms-auto-tests-v1", TEMPLATE_SHA));

        verifyNoInteractions(baselines);
    }

    @Test
    void isReadyAnswersTheRequireReadyRuleWithoutThrowing() {
        when(baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, BaselineStatus.READY))
                .thenReturn(Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.READY)), Optional.empty());

        assertThat(service.isReady(challenge(BUG_FIXING, TEMPLATE_SHA))).isTrue();
        assertThat(service.isReady(challenge(BUG_FIXING, TEMPLATE_SHA))).isFalse();
    }

    @Test
    void isReadyPassesAnotherTypeWithoutLookingAtTheRuns() {
        assertThat(service.isReady(challenge("java-algorithms-auto-tests-v1", TEMPLATE_SHA))).isTrue();

        verifyNoInteractions(baselines);
    }

    @Test
    void hasRunTellsWhetherAnyRunWasRequested() {
        when(baselines.findFirstByChallengeIdOrderByRequestedAtDesc(CHALLENGE_ID))
                .thenReturn(Optional.empty(), Optional.of(baseline(TEMPLATE_SHA, BaselineStatus.FAILED)));

        assertThat(service.hasRun(CHALLENGE_ID)).isFalse();
        assertThat(service.hasRun(CHALLENGE_ID)).isTrue();
    }

    @Test
    void recordsTheExecutionIdOfARunInFlight() {
        BugFixBaselineEntity pending = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("exec-1"));

        service.dispatch(pending.getId().toString());

        ArgumentCaptor<BaselineRun> run = ArgumentCaptor.forClass(BaselineRun.class);
        verify(runner).start(run.capture());
        assertThat(run.getValue().getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(run.getValue().correlationKey()).isEqualTo("bug-fix-baseline:" + pending.getId());
        assertThat(pending.getSandboxExecutionId()).isEqualTo("exec-1");
        assertThat(pending.isPending()).isTrue();
    }

    @Test
    void dispatchesARepeatedEventOnlyOnce() {
        BugFixBaselineEntity pending = stubPendingRun();
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(1, 0);
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("exec-1"));

        service.dispatch(pending.getId().toString());
        service.dispatch(pending.getId().toString());

        verify(runner).start(any());
    }

    @Test
    void completesARunThatAlreadyEnded() {
        BugFixBaselineEntity pending = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.ended(BaselineOutcome.of(
                RunnerResult.of(null, List.of(CaseResult.builder().caseId("T#divides").passed(false).build())))));

        service.dispatch(pending.getId().toString());

        assertThat(pending.getStatus()).isEqualTo(BaselineStatus.READY);
    }

    private BugFixBaselineService withWorkspace(
            ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService workspace) {
        BugFixBaselineService wired = new BugFixBaselineService(baselines, challenges, runners, events,
                transactionManager, new ChallengeAccessPolicy(new RequestTeachingMemberships(membership)), workspace);
        wired.setComponentStacks(mock(ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch.class));
        return wired;
    }

    @Test
    void aConsoleChallengeAlsoReadsTheCompositionAtDispatchBecauseItMayGradeAFrontend() {
        BugFixBaselineEntity pending = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("exec-1"));
        var workspace = mock(ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService.class);

        withWorkspace(workspace).dispatch(pending.getId().toString());

        verify(workspace).readInlineTemplate(any(), any(), any());
        verify(runner).start(any());
    }

    @Test
    void aWebChallengeReadsTheCompositionAtDispatch() {
        BugFixBaselineEntity pending = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenReturn(BaselineHandoff.inFlight("exec-1"));
        var workspace = mock(ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService.class);

        withWorkspace(workspace).dispatch(pending.getId().toString());

        verify(workspace).readInlineTemplate(any(), any(), any());
    }

    @Test
    void failsTheRunWithoutARunnerOrWhenTheStartThrows() {
        BugFixBaselineEntity first = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(null);
        service.dispatch(first.getId().toString());
        assertThat(first.getReason()).isEqualTo(BugFixBaselineService.NO_RUNNER);

        BugFixBaselineEntity second = stubPendingRun();
        when(runners.getIfAvailable()).thenReturn(runner);
        when(runner.start(any())).thenThrow(new IllegalStateException("boom"));
        service.dispatch(second.getId().toString());
        assertThat(second.getReason()).isEqualTo(BugFixBaselineService.START_FAILED);
    }

    @Test
    void dispatchesNothingForARunThatIsNotPendingOrWhoseChallengeIsGone() {
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(0, 1);
        BugFixBaselineEntity done = baseline(TEMPLATE_SHA, BaselineStatus.READY);
        BugFixBaselineEntity orphan = BugFixBaselineEntity.pending("gone", TEMPLATE_SHA, TESTS_SHA, Instant.now());
        when(baselines.findById(orphan.getId())).thenReturn(Optional.of(orphan));
        when(challenges.findByIdWithType("gone")).thenReturn(Optional.empty());

        service.dispatch(done.getId().toString());
        service.dispatch(orphan.getId().toString());

        verifyNoInteractions(runners);
    }

    @Test
    void knowsWhichExecutionsArePendingRuns() {
        BugFixBaselineEntity pending = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, Instant.now());
        when(baselines.findBySandboxExecutionId("exec-1")).thenReturn(Optional.of(pending));
        when(baselines.findBySandboxExecutionId("exec-2")).thenReturn(Optional.of(
                baseline(TEMPLATE_SHA, BaselineStatus.READY)));
        when(baselines.findBySandboxExecutionId("exec-3")).thenReturn(Optional.empty());

        assertThat(service.isAwaiting("exec-1")).isTrue();
        assertThat(service.isAwaiting("exec-2")).isFalse();
        assertThat(service.isAwaiting("exec-3")).isFalse();
        assertThat(service.isAwaiting(null)).isFalse();
    }

    @Test
    void recordsEachKindOfSandboxAnswer() {
        BugFixBaselineEntity graded = pendingWithExecution("exec-1");
        BugFixBaselineEntity ungraded = pendingWithExecution("exec-2");
        BugFixBaselineEntity cutShort = pendingWithExecution("exec-3");
        BugFixBaselineEntity failed = pendingWithExecution("exec-4");

        service.recordSandboxAnswer("exec-1", SandboxResult.builder().runnerResult(RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("T#adds").passed(true).build()))).build());
        service.recordSandboxAnswer("exec-2", SandboxResult.builder().ungradedFeedback("suite broken").build());
        service.recordCutShort("exec-3");
        service.recordSandboxFailure("exec-4");

        assertThat(graded.getStatus()).isEqualTo(BaselineStatus.INVALID);
        assertThat(ungraded.getReason()).isEqualTo(BugFixBaselineService.NOT_GRADED + ": suite broken");
        assertThat(cutShort.getReason()).isEqualTo(BugFixBaselineService.CUT_SHORT);
        assertThat(failed.getReason()).isEqualTo(BugFixBaselineService.SANDBOX_FAILED);
    }

    @Test
    void acceptsAResultCorrelatedByBaselineBeforeTheExecutionIdWasStored() {
        BugFixBaselineEntity pending = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, Instant.now());
        when(baselines.findById(pending.getId())).thenReturn(Optional.of(pending));
        SandboxResult result = SandboxResult.builder().sandboxExecutionId("exec-early")
                .runnerResult(RunnerResult.of(null, List.of(CaseResult.builder().caseId("T#bug")
                        .passed(false).build()))).build();

        boolean recorded = service.recordSandboxAnswerByCorrelation(
                BugFixBaselineRunner.CORRELATION_PREFIX + pending.getId(), result);

        assertThat(recorded).isTrue();
        assertThat(pending.getStatus()).isEqualTo(BaselineStatus.READY);
    }

    @Test
    void ignoresAnAnswerForARunThatIsNoLongerPending() {
        BugFixBaselineEntity done = baseline(TEMPLATE_SHA, BaselineStatus.READY);
        when(baselines.findBySandboxExecutionId("exec-1")).thenReturn(Optional.of(done));

        service.recordSandboxFailure("exec-1");

        assertThat(done.getStatus()).isEqualTo(BaselineStatus.READY);
    }

    private BugFixBaselineEntity stubPendingRun() {
        BugFixBaselineEntity pending = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, Instant.now());
        when(baselines.claimDispatch(any(), any(), any())).thenReturn(1);
        when(baselines.findById(pending.getId())).thenReturn(Optional.of(pending));
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(challenge(BUG_FIXING, TEMPLATE_SHA)));
        return pending;
    }

    private BugFixBaselineEntity pendingWithExecution(String executionId) {
        BugFixBaselineEntity pending = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA, Instant.now());
        pending.recordExecutionId(executionId);
        when(baselines.findBySandboxExecutionId(executionId)).thenReturn(Optional.of(pending));
        return pending;
    }

    private static void assertRefused(Runnable call, HttpStatus status, PracticalErrorCode code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(BugFixBaselineException.class, failure -> {
            assertThat(failure.getStatus()).isEqualTo(status);
            assertThat(failure.getCode()).isEqualTo(code);
        });
    }

    private static BugFixBaselineEntity baseline(String templateSha, BaselineStatus status) {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending(CHALLENGE_ID, templateSha, TESTS_SHA,
                Instant.now());
        if (status != BaselineStatus.PENDING) {
            baseline.complete(new BaselineOutcome(status, List.of("T#divides"), List.of("T#adds"), null),
                    Instant.now());
        }
        return baseline;
    }

    private static PracticalChallengeEntity challenge(String typeId, String templateSha) {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).userCreatorId(OWNER)
                .repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha(templateSha).testsVersionCommitSha(TESTS_SHA)
                .challengeType(ChallengeTypeEntity.builder().id(typeId).profile(profile).build()).build();
    }

    @Test
    void staleRunsWithOrWithoutAnExecutionIdBecomeFailedAndRetryable() {
        BugFixBaselineEntity lostDispatch = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA,
                Instant.now().minusSeconds(3600));
        BugFixBaselineEntity lostResult = BugFixBaselineEntity.pending(CHALLENGE_ID, TEMPLATE_SHA, TESTS_SHA,
                Instant.now().minusSeconds(3600));
        lostResult.recordExecutionId("lost-execution");
        when(challenges.findBugFixingChallengeIds()).thenReturn(List.of(CHALLENGE_ID));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBeforeAndChallengeIdIn(
                any(), any(), any(), any())).thenReturn(List.of(lostDispatch));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNullAndChallengeIdIn(any(), any(), any()))
                .thenReturn(List.of(lostResult));
        when(baselines.findById(lostDispatch.getId())).thenReturn(Optional.of(lostDispatch));
        when(baselines.findById(lostResult.getId())).thenReturn(Optional.of(lostResult));
        when(baselines.claimRecovery(any(), any(), any(), any())).thenReturn(1);

        service.retryUnrecordedDispatches();

        assertThat(lostDispatch.getStatus()).isEqualTo(BaselineStatus.FAILED);
        assertThat(lostResult.getStatus()).isEqualTo(BaselineStatus.FAILED);
        verifyNoInteractions(runners);
        verify(events).publishEvent(new BugFixBaselineRecoveryRequested(lostResult.getId().toString(), "lost-execution"));
    }

}
