package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRequest;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DeclaredComponentsReader;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The phase-2 regrade runner: the sandbox request names the platform snapshot, never
 * the attempt, and each failure leaves a row in ERROR with its reason.
 */
class SandboxRegradeRunnerTest {

    private static final UUID REGRADE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String SNAPSHOT_SHA = "5".repeat(40);
    private static final RegradeSnapshot SNAPSHOT = new RegradeSnapshot("Acme/regrades", SNAPSHOT_SHA);
    private static final UUID PUBLICATION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final PublishedCompositionPort UNPINNED = attempt -> Optional.empty();

    private RegradeSnapshotStore snapshots;
    private AttemptRegradeRepository regrades;
    private SandboxExecutionClient sandbox;
    private SandboxRegradeRunner runner;
    private AttemptEntity attempt;
    private PracticalChallengeEntity challenge;
    private EvaluationProfile profile;
    private String profileId;

    @BeforeEach
    void wire() {
        snapshots = mock(RegradeSnapshotStore.class);
        regrades = mock(AttemptRegradeRepository.class);
        sandbox = mock(SandboxExecutionClient.class);
        ToolchainRegistry toolchains = new ToolchainRegistry(List.of(new JavaToolchainModule()));
        profileId = toolchains.find(ProgrammingLanguage.JAVA).orElseThrow().descriptor().sandboxProfileId();
        runner = new SandboxRegradeRunner(snapshots, regrades, sandbox, new SandboxClientProperties(), toolchains,
                ComponentStackDispatch.disabled(), UNPINNED);
        challengeWithStack(null);
        when(regrades.recordSnapshot(eq(REGRADE), any())).thenReturn(true);
        profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVA).build();
    }

    private void challengeWithStack(String stackId) {
        challenge = PracticalChallengeEntity.builder()
                .id("challenge-1").courseId("course-1")
                .repositoryUrl("https://github.com/Acme/challenge-tests")
                .testsVersionCommitSha("9".repeat(40)).stackId(stackId).build();
        attempt = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .courseCohortId("cohort-1").practicalChallenge(challenge).build();
    }

    @Test
    void theRequestNamesThePlatformSnapshotAndTheRegradeIdentity() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("exec-1").build());

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.PENDING);
        assertThat(outcome.sandboxExecutionId()).isEqualTo("exec-1");
        assertThat(outcome.snapshot()).isEqualTo(SNAPSHOT);
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        SandboxExecutionRequest request = sent.getValue();
        assertThat(request.getIdempotencyKey()).isEqualTo("regrade:" + REGRADE);
        assertThat(request.getAttemptId()).isEqualTo("regrade:" + REGRADE);
        assertThat(request.getSourceRepo()).isEqualTo("Acme/regrades");
        assertThat(request.getSourceSha()).isEqualTo(SNAPSHOT_SHA);
        assertThat(request.getTestsRepo()).isEqualTo("Acme/challenge-tests");
        assertThat(request.getTestsSha()).isEqualTo("9".repeat(40));
        assertThat(request.getTestsPath()).isEqualTo("tests");
        assertThat(request.getProfileId()).isEqualTo(profileId);
        assertThat(request.getStudentId()).isEqualTo("student-1");
        assertThat(request.getCourseId()).isEqualTo("cohort-1");
    }

    @Test
    void aWebStackChallengeSendsTheComponentStacksAndProfileOfItsFrozenPublication() {
        runner = runnerWith(SpringContractStacks.dispatch(true), frozen("spring-boot"));
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("e").build());
        challengeWithStack(SpringContractStacks.SPRING_STACK);

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.PENDING);
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(sent.getValue().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
        assertThat(sent.getValue().getPublicationId()).isEqualTo(PUBLICATION.toString());
        assertThat(sent.getValue().getPublicationRevision()).isEqualTo("rev-1");
    }

    @Test
    void aJavaScriptChallengeWithASpringComponentIsRegradedWithVitestAndSendsTheSpringStack() {
        runner = new SandboxRegradeRunner(snapshots, regrades, sandbox, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new JavaScriptToolchainModule())),
                SpringContractStacks.dispatch(true), frozen("spring-boot"));
        profile = EvaluationProfile.builder().language(ProgrammingLanguage.JAVASCRIPT).build();
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("e").build());

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.PENDING);
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("node22-vitest");
        assertThat(sent.getValue().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotTravelEndsInErrorBeforeAnythingIsCommitted() {
        for (ComponentStackDispatch stacks : List.of(SpringContractStacks.dispatch(false),
                SpringContractStacks.dispatch(true))) {
            for (PublishedCompositionPort published : List.of(UNPINNED, frozen("java-console"))) {
                runner = runnerWith(stacks, published);
                challengeWithStack(SpringContractStacks.SPRING_STACK);

                RegradeOutcome outcome = runner.run(request());

                assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
                assertThat(outcome.errorReason()).isEqualTo(SandboxRegradeRunner.WEB_STACK_NOT_DISPATCHABLE);
                assertThat(outcome.snapshot()).isNull();
            }
        }
        verifyNoInteractions(snapshots, sandbox);
    }

    @Test
    void aChallengeWithoutAWebStackSendsTheStacksOfItsPublicationLikeAFirstGrade() {
        for (String stackId : java.util.Arrays.asList(null, SpringContractStacks.CONSOLE_STACK)) {
            sandbox = mock(SandboxExecutionClient.class);
            runner = runnerWith(SpringContractStacks.dispatch(true), frozenTests("spring-boot", "f".repeat(40)));
            when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
            when(sandbox.submitExecution(any())).thenReturn(
                    SandboxExecutionResult.builder().executionId("e").build());
            challengeWithStack(stackId);

            runner.run(request());

            ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
            verify(sandbox).submitExecution(sent.capture());
            assertThat(sent.getValue().getProfileId()).isEqualTo("java21-spring");
            assertThat(sent.getValue().getComponentStacks()).containsExactly(new ComponentStack("api", "spring-boot"));
            assertThat(sent.getValue().getPublicationId()).isEqualTo(PUBLICATION.toString());
            assertThat(sent.getValue().getPublicationRevision()).isEqualTo("rev-1");
            assertThat(sent.getValue().getTestsSha()).isEqualTo("f".repeat(40));
        }
    }

    @Test
    void aChallengeWhosePublicationHasNoStacksSendsExactlyWhatItSentBefore() {
        runner = runnerWith(SpringContractStacks.dispatch(true), frozen(null));
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("e").build());

        runner.run(request());

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue()).isEqualTo(SandboxExecutionRequest.builder()
                .attemptId("regrade:" + REGRADE).profileId(profileId).studentId("student-1").courseId("cohort-1")
                .sourceRepo("Acme/regrades").sourceSha(SNAPSHOT_SHA).testsRepo("Acme/challenge-tests")
                .testsSha("9".repeat(40)).testsPath("tests").idempotencyKey("regrade:" + REGRADE).build());
    }

    @Test
    void aRetestRunsAgainstTheTestsItsBatchPinnedNotTheFrozenOnesOfTheAttempt() {
        RegradeRequest retest = new RegradeRequest(REGRADE, attempt,
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()),
                List.of(), profile, null, null, "7".repeat(40));

        assertThat(testsShaSentWith(frozenTests("spring-boot", "9".repeat(40)), null, retest)).isEqualTo("7".repeat(40));
    }

    private String testsShaSentWith(PublishedCompositionPort published, String stackId, RegradeRequest... override) {
        runner = runnerWith(SpringContractStacks.dispatch(true), published);
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("e").build());
        challengeWithStack(stackId);

        runner.run(override.length > 0 ? override[0] : request());

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        return sent.getValue().getTestsSha();
    }

    private static PublishedCompositionPort frozenTests(String stackId, String testsSha) {
        PublishedComposition stacked = frozen(stackId).publishedCompositionOf(null).orElseThrow();
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, "rev-1", stacked.document(), Map.of(),
                testsSha));
    }

    private List<ComponentStack> stacksSentWith(PublishedCompositionPort published, RegradeRequest... override) {
        return stacksSentWith(published, DeclaredComponentsReader.none(), override);
    }

    private List<ComponentStack> stacksSentWith(PublishedCompositionPort published, DeclaredComponentsReader reader,
            RegradeRequest... override) {
        runner = runnerWith(SpringContractStacks.dispatch(true, reader), published);
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("e").build());
        challengeWithStack(null);

        runner.run(override.length > 0 ? override[0] : request());

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        return sent.getValue().getComponentStacks();
    }

    private static PublishedCompositionPort declaring(String testsSha, List<String> declared) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(
                new CompositionDocument.Component("api", "java", "java-21", ExecutionFunction.BACKEND,
                        ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(), List.of(), "spring-boot", null),
                new CompositionDocument.Component("web", "javascript", "node-22", ExecutionFunction.FRONTEND,
                        ExecutionMode.BROWSER_DEV_SERVER, "web", List.of(), List.of(), List.of(),
                        "javascript-frontend", null)));
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, "rev-1", document, Map.of(), testsSha,
                declared));
    }

    @Test
    void aRegradeWithTheFrozenTestsSendsOnlyTheStacksTheEvaluationDeclares() {
        assertThat(stacksSentWith(declaring("9".repeat(40), List.of("api"))))
                .containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aRegradeThatOverridesTheTestsCommitSendsTheStacksTheEvaluationAtThatCommitDeclares() {
        RegradeRequest bugFix = request(new BugFixEvaluationReferences("7".repeat(40), "8".repeat(40),
                "00000000-0000-0000-0000-000000000001"));
        DeclaredComponentsReader reader = (challengeId, testsSha) -> "8".repeat(40).equals(testsSha)
                ? Optional.of(List.of("api")) : Optional.empty();

        assertThat(stacksSentWith(declaring("9".repeat(40), List.of("api", "web")), reader, bugFix))
                .containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aRegradeThatOverridesTheTestsCommitSendsEveryStackWhenItsEvaluationCannotBeRead() {
        RegradeRequest bugFix = request(new BugFixEvaluationReferences("7".repeat(40), "8".repeat(40),
                "00000000-0000-0000-0000-000000000001"));

        assertThat(stacksSentWith(declaring("9".repeat(40), List.of("api")), bugFix))
                .containsExactly(new ComponentStack("api", "spring-boot"),
                        new ComponentStack("web", "javascript-frontend"));
    }

    @Test
    void aRegradeOfAPublicationWithoutDeclaredComponentsReadsThemFromTheFrozenCommit() {
        DeclaredComponentsReader reader = (challengeId, testsSha) -> "9".repeat(40).equals(testsSha)
                ? Optional.of(List.of("api")) : Optional.empty();

        assertThat(stacksSentWith(declaring("9".repeat(40), null), reader))
                .containsExactly(new ComponentStack("api", "spring-boot"));
    }

    @Test
    void aPublishedAttemptIsRegradedWithTheTestsItsPublicationFroze() {
        String frozenSha = "4".repeat(40);

        assertThat(testsShaSentWith(frozenTests("spring-boot", frozenSha), SpringContractStacks.SPRING_STACK))
                .isEqualTo(frozenSha);
    }

    @Test
    void aPublishedAttemptOfAChallengeWithoutAWebStackAlsoUsesItsFrozenTests() {
        String frozenSha = "4".repeat(40);

        assertThat(testsShaSentWith(frozenTests("spring-boot", frozenSha), null)).isEqualTo(frozenSha);
    }

    @Test
    void anAttemptWithoutAPublicationOrAFrozenCommitKeepsTheTestsOfTheChallenge() {
        assertThat(testsShaSentWith(UNPINNED, null)).isEqualTo("9".repeat(40));
    }

    @Test
    void aPublicationThatFrozeNoTestsKeepsTheTestsOfTheChallenge() {
        assertThat(testsShaSentWith(frozenTests("spring-boot", null), null)).isEqualTo("9".repeat(40));
    }

    @Test
    void theReferencesOfABugFixRegradeWinOverThePublication() {
        challengeWithStack(null);
        RegradeRequest bugFix = request(new BugFixEvaluationReferences("7".repeat(40), "8".repeat(40),
                "00000000-0000-0000-0000-000000000001"));

        assertThat(testsShaSentWith(frozenTests("spring-boot", "4".repeat(40)), null, bugFix)).isEqualTo("8".repeat(40));
    }

    @Test
    void bugFixRegradeUsesTheTestsCommitPinnedToTheAttempt() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        runner.run(request(new BugFixEvaluationReferences("7".repeat(40), "8".repeat(40),
                "00000000-0000-0000-0000-000000000001")));

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getTestsSha()).isEqualTo("8".repeat(40));
    }

    @Test
    void refactoringRegradeUsesTheTestsCommitPinnedToTheAttempt() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        runner.run(request(null, new RefactoringEvaluationReferences("6".repeat(40), "7".repeat(40),
                "00000000-0000-0000-0000-000000000002")));

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getTestsSha()).isEqualTo("7".repeat(40));
    }

    @Test
    void anUnavailableSandboxEndsInErrorWithItsReasonAndKeepsTheSnapshot() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenThrow(new SandboxUnavailableException("down"));

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(outcome.errorReason()).isEqualTo(AttemptRegrade.SANDBOX_UNAVAILABLE);
        assertThat(outcome.snapshot()).isEqualTo(SNAPSHOT);
    }

    @Test
    void aRejectedRunEndsInErrorWithItsReasonAndIsNotTakenForUnavailable() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenThrow(new SandboxRejectedException("refused"));

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(outcome.errorReason()).isEqualTo(AttemptRegrade.SANDBOX_REJECTED);
    }

    @Test
    void aFailedCommitDispatchesNothingAndEndsInError() {
        when(snapshots.publish(any(), any(), any())).thenThrow(new IllegalStateException("provider down"));

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(outcome.errorReason()).isEqualTo(AttemptRegrade.SNAPSHOT_FAILED);
        assertThat(outcome.snapshot()).isNull();
        verifyNoInteractions(sandbox);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void theSnapshotIsRegisteredBeforeTheSandboxIsDispatched() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("exec-1").build());

        runner.run(request());

        InOrder order = inOrder(snapshots, regrades, sandbox);
        order.verify(snapshots).publish(eq(attempt), eq(REGRADE), any());
        order.verify(regrades).recordSnapshot(REGRADE, SNAPSHOT);
        order.verify(sandbox).submitExecution(any());
    }

    @Test
    void aSnapshotThatCannotBeRegisteredIsNotDispatched() {
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(regrades.recordSnapshot(REGRADE, SNAPSHOT)).thenReturn(false);

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(outcome.errorReason()).isEqualTo(AttemptRegrade.SNAPSHOT_FAILED);
        assertThat(outcome.snapshot()).isEqualTo(SNAPSHOT);
        verifyNoInteractions(sandbox);
    }

    @Test
    void anIncompleteSnapshotIsNotRegisteredNorDispatched() {
        when(snapshots.publish(any(), any(), any())).thenReturn(new RegradeSnapshot("Acme/regrades", " "));

        RegradeOutcome outcome = runner.run(request());

        assertThat(outcome.status()).isEqualTo(RegradeStatus.ERROR);
        assertThat(outcome.errorReason()).isEqualTo(AttemptRegrade.SNAPSHOT_FAILED);
        verify(regrades, never()).recordSnapshot(any(), any());
        verifyNoInteractions(sandbox);
    }

    @Test
    void theDispatchUsesTheAttemptCohortEvenWhenTheChallengeHasNoCourse() {
        PracticalChallengeEntity withoutCourse = PracticalChallengeEntity.builder()
                .id("challenge-1").repositoryUrl("https://github.com/Acme/challenge-tests")
                .testsVersionCommitSha("9".repeat(40)).build();
        AttemptEntity cohortAttempt = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .courseCohortId("cohort-1").practicalChallenge(withoutCourse).build();
        when(snapshots.publish(any(), any(), any())).thenReturn(SNAPSHOT);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("exec-1").build());

        runner.run(request(cohortAttempt));

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getCourseId()).isEqualTo("cohort-1");
    }

    @Test
    void anAttemptWithoutACohortIsNotCommittedNorDispatched() {
        AttemptEntity withoutCohort = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .practicalChallenge(challenge).build();

        assertThatThrownBy(() -> runner.run(request(withoutCohort)))
                .isInstanceOf(InvalidEvaluationRequestException.class);

        verifyNoInteractions(snapshots, sandbox);
    }

    @Test
    void aBlankCohortIsNotDispatched() {
        AttemptEntity blankCohort = AttemptEntity.builder().id("attempt-1").studentId("student-1")
                .courseCohortId("  ").practicalChallenge(challenge).build();

        assertThatThrownBy(() -> runner.run(request(blankCohort)))
                .isInstanceOf(InvalidEvaluationRequestException.class);

        verifyNoInteractions(snapshots, sandbox);
    }

    private RegradeRequest request() {
        return new RegradeRequest(REGRADE, attempt,
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()),
                List.of(), profile, null, null);
    }

    private RegradeRequest request(AttemptEntity target) {
        return new RegradeRequest(REGRADE, target,
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()),
                List.of(), profile, null, null);
    }

    private RegradeRequest request(BugFixEvaluationReferences references) {
        return request(references, null);
    }

    private RegradeRequest request(BugFixEvaluationReferences references,
            RefactoringEvaluationReferences refactoringReferences) {
        return new RegradeRequest(REGRADE, attempt,
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()),
                List.of(), profile, references, refactoringReferences);
    }

    private SandboxRegradeRunner runnerWith(ComponentStackDispatch stacks, PublishedCompositionPort published) {
        return new SandboxRegradeRunner(snapshots, regrades, sandbox, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), stacks, published);
    }

    private static PublishedCompositionPort frozen(String stackId) {
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, 1, List.of(
                new CompositionDocument.Component("api", "java", "java-21", ExecutionFunction.BACKEND,
                        ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(), List.of(), stackId, null)));
        return attempt -> Optional.of(new PublishedComposition(PUBLICATION, "rev-1", document, Map.of()));
    }
}
