package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SandboxBugFixBaselineRunnerTest {

    private static final String TEMPLATE_SHA = "a".repeat(40);

    private static final String TESTS_SHA = "b".repeat(40);

    @Mock
    private SandboxExecutionClient client;

    private SandboxBugFixBaselineRunner runner;

    @BeforeEach
    void setUp() {
        runner = new SandboxBugFixBaselineRunner(client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), ComponentStackDispatch.disabled());
    }

    private SandboxBugFixBaselineRunner webRunner(boolean dispatchesStacks) {
        return new SandboxBugFixBaselineRunner(client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())),
                SpringContractStacks.dispatch(dispatchesStacks));
    }

    private static CompositionDocument composition(String stackId) {
        return new CompositionDocument(CompositionDocument.VERSION, 1,
                List.of(component("component-1", stackId), component("component-2", null)));
    }

    private static CompositionDocument.Component component(String id, String stackId) {
        return new CompositionDocument.Component(id, "java", "java21", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(), List.of(), stackId, null);
    }

    /** A console Java backend at the root and a TypeScript frontend graded with its own stack. */
    private static CompositionDocument consoleWithGradedFrontend() {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(
                new CompositionDocument.Component("api", "java", "java", ExecutionFunction.BACKEND,
                        ExecutionMode.CONSOLE, ".", List.of(), List.of(), List.of(), null, null),
                new CompositionDocument.Component("web", "typescript", "node", ExecutionFunction.FRONTEND,
                        ExecutionMode.BROWSER_DEV_SERVER, "frontend", List.of(), List.of(), List.of(),
                        SpringContractStacks.TYPESCRIPT_FRONTEND_STACK, null)));
    }

    @Test
    void aConsoleChallengeWhoseCompositionGradesAFrontendRunsTheOriginalCodeOfBothComponents() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        BaselineHandoff handoff = webRunner(true).start(run("https://github.com/org/c", ProgrammingLanguage.JAVA,
                TESTS_SHA, "p", "c", null).toBuilder().composition(consoleWithGradedFrontend()).build());

        assertThat(handoff.executionId()).isEqualTo("exec-1");
        var request = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-junit");
        assertThat(request.getValue().getComponentStacks()).containsExactly(
                new ar.edu.utn.frc.tup.p4.sandbox.ComponentStack("web", SpringContractStacks.TYPESCRIPT_FRONTEND_STACK));
    }

    @Test
    void aGradedFrontendInADeploymentThatSendsNoStacksFailsInsteadOfRunningTheBackendAlone() {
        BaselineHandoff handoff = webRunner(false).start(run("https://github.com/org/c", ProgrammingLanguage.JAVA,
                TESTS_SHA, "p", "c", null).toBuilder().composition(consoleWithGradedFrontend()).build());

        assertThat(handoff.outcome().reason()).isEqualTo(SandboxBugFixBaselineRunner.COMPONENT_STACKS_UNRESOLVED);
        verifyNoInteractions(client);
    }

    @Test
    void aFrontendTheEvaluationAtTheTestsCommitDoesNotDeclareIsLeftOutOfTheRun() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        SandboxBugFixBaselineRunner declaring = new SandboxBugFixBaselineRunner(client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true,
                        (challengeId, testsSha) -> java.util.Optional.of(List.of("api"))));

        BaselineHandoff handoff = declaring.start(run("https://github.com/org/c", ProgrammingLanguage.JAVA,
                TESTS_SHA, "p", "c", null).toBuilder().composition(consoleWithGradedFrontend()).build());

        assertThat(handoff.executionId()).isEqualTo("exec-1");
        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-junit");
        assertThat(request.getValue().getComponentStacks()).isNullOrEmpty();
    }

    @Test
    void aWebStackChallengeSendsTheStacksOfItsCompositionAndTheProfileTheyNeed() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        BaselineHandoff handoff = webRunner(true).start(run("https://github.com/org/c", ProgrammingLanguage.JAVA,
                TESTS_SHA, "p", "c", SpringContractStacks.SPRING_STACK).toBuilder()
                .composition(composition(SpringContractStacks.SPRING_STACK)).build());

        assertThat(handoff.executionId()).isEqualTo("exec-1");
        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(request.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
        assertThat(request.getValue().getTestsSha()).isEqualTo(TESTS_SHA);
    }

    @Test
    void onlyTheComponentsTheEvaluationAtTheTestsCommitDeclaresTravelWithTheirStacks() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        SandboxBugFixBaselineRunner declaring = new SandboxBugFixBaselineRunner(client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true,
                        (challengeId, testsSha) -> "challenge-1".equals(challengeId) && TESTS_SHA.equals(testsSha)
                                ? java.util.Optional.of(List.of("component-1")) : java.util.Optional.empty()));

        declaring.start(run("https://github.com/org/c", ProgrammingLanguage.JAVA, TESTS_SHA, "p", "c",
                SpringContractStacks.SPRING_STACK).toBuilder()
                .composition(new CompositionDocument(CompositionDocument.VERSION, 1,
                        List.of(component("component-1", SpringContractStacks.SPRING_STACK),
                                component("component-2", SpringContractStacks.SPRING_STACK)))).build());

        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotBeDeterminedIsNotSentAndSaysWhy() {
        BaselineRun noComposition = run("https://github.com/org/c", ProgrammingLanguage.JAVA, TESTS_SHA, "p", "c",
                SpringContractStacks.SPRING_STACK);
        BaselineRun noStacks = noComposition.toBuilder().composition(new CompositionDocument(
                CompositionDocument.VERSION, 1, List.of(component("component-1", null)))).build();
        BaselineRun withStacks = noComposition.toBuilder()
                .composition(composition(SpringContractStacks.SPRING_STACK)).build();

        for (BaselineHandoff handoff : List.of(webRunner(true).start(noComposition), webRunner(true).start(noStacks),
                webRunner(false).start(withStacks))) {
            assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.FAILED);
            assertThat(handoff.outcome().reason()).isEqualTo(SandboxBugFixBaselineRunner.STACKS_UNRESOLVED);
        }
        verify(client, org.mockito.Mockito.never()).submitExecution(any());
    }

    @Test
    void aConsoleStackChallengeIsStillRunWithTheToolchainProfile() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        SandboxBugFixBaselineRunner console = new SandboxBugFixBaselineRunner(client, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true));

        console.start(run("https://github.com/org/c", ProgrammingLanguage.JAVA, TESTS_SHA, "p", "c",
                SpringContractStacks.CONSOLE_STACK));

        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-junit");
    }

    @Test
    void handsTheTemplateCommitToTheSandboxAsTheSource() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        BaselineHandoff handoff = runner.start(run("https://github.com/org/challenge-1", ProgrammingLanguage.JAVA,
                TESTS_SHA, "professor-1", "course-1"));

        assertThat(handoff.executionId()).isEqualTo("exec-1");
        assertThat(handoff.outcome()).isNull();
        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getAttemptId()).isEqualTo("bug-fix-baseline:run-1");
        assertThat(request.getValue().getIdempotencyKey()).isEqualTo("bug-fix-baseline:run-1");
        assertThat(request.getValue().getSourceRepo()).isEqualTo("org/challenge-1");
        assertThat(request.getValue().getSourceSha()).isEqualTo(TEMPLATE_SHA);
        assertThat(request.getValue().getTestsRepo()).isEqualTo("org/challenge-1");
        assertThat(request.getValue().getTestsSha()).isEqualTo(TESTS_SHA);
        assertThat(request.getValue().getStudentId()).isEqualTo("professor-1");
        assertThat(request.getValue().getCourseId()).isEqualTo("course-1");
    }

    @Test
    void namesTheChallengeWhenTheCreatorOrTheCourseIsMissing() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        runner.start(run("https://github.com/org/challenge-1", ProgrammingLanguage.JAVA, TESTS_SHA, null, " "));

        ArgumentCaptor<SandboxExecutionRequest> request = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(request.capture());
        assertThat(request.getValue().getStudentId()).isEqualTo("challenge-1");
        assertThat(request.getValue().getCourseId()).isEqualTo("challenge-1");
    }

    @Test
    void failsWithoutTestsLanguageOrValidRepository() {
        assertFailed(runner.start(run("https://github.com/org/c", ProgrammingLanguage.JAVA, null, "p", "c")),
                SandboxBugFixBaselineRunner.NO_TESTS);
        assertFailed(runner.start(run("https://github.com/org/c", null, TESTS_SHA, "p", "c")),
                SandboxBugFixBaselineRunner.NO_TOOLCHAIN);
        assertFailed(runner.start(run("not a repository", ProgrammingLanguage.JAVA, TESTS_SHA, "p", "c")),
                SandboxBugFixBaselineRunner.BAD_REPOSITORY);
        verifyNoInteractions(client);
    }

    @Test
    void failsWhenTheSandboxRefusesOrIsUnavailable() {
        when(client.submitExecution(any())).thenThrow(new SandboxRejectedException("bad profile"))
                .thenThrow(new SandboxUnavailableException("down"));
        BaselineRun run = run("https://github.com/org/c", ProgrammingLanguage.JAVA, TESTS_SHA, "p", "c");

        assertFailed(runner.start(run), SandboxBugFixBaselineRunner.REJECTED_PREFIX + "bad profile");
        assertFailed(runner.start(run), SandboxBugFixBaselineRunner.UNAVAILABLE);
    }

    private static void assertFailed(BaselineHandoff handoff, String reason) {
        assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(handoff.outcome().reason()).isEqualTo(reason);
    }

    private static BaselineRun run(String repository, ProgrammingLanguage language, String testsSha, String creator,
            String course) {
        return run(repository, language, testsSha, creator, course, null);
    }

    private static BaselineRun run(String repository, ProgrammingLanguage language, String testsSha, String creator,
            String course, String stackId) {
        return BaselineRun.builder().challengeStackId(stackId).baselineId("run-1").challengeId("challenge-1")
                .repositoryUrl(repository).courseId(course).creatorId(creator).language(language).templateCommitSha(TEMPLATE_SHA)
                .testsCommitSha(testsSha).build();
    }
}
