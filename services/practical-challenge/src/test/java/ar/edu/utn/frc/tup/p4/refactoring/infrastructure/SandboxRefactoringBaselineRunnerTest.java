package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A starter run takes no publication, so its component stacks come from the composition of the template at the
 * same commits: a web challenge is sent with its stacks and the profile they need, and a challenge whose stacks
 * cannot be determined is never sent, because the Sandbox would run the service as a console. Any other
 * challenge is sent as before.
 */
class SandboxRefactoringBaselineRunnerTest {

    private static final String BASELINE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333").toString();

    private static final String TEMPLATE_SHA = "a".repeat(40);

    private static final String TESTS_SHA = "b".repeat(40);

    private final SandboxExecutionClient client = mock(SandboxExecutionClient.class);

    private final SandboxRefactoringBaselineRunner runner = new SandboxRefactoringBaselineRunner(client,
            new SandboxClientProperties(), new ToolchainRegistry(List.of(new JavaToolchainModule())),
            SpringContractStacks.dispatch(true));

    @Test
    void aWebStackChallengeSendsTheStacksOfItsCompositionAndTheProfileTheyNeed() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        BaselineHandoff handoff = runner.start(run(SpringContractStacks.SPRING_STACK).toBuilder()
                .composition(composition(SpringContractStacks.SPRING_STACK)).build());

        assertThat(handoff.executionId()).isEqualTo("exec-1");
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(sent.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
        assertThat(sent.getValue().getTestsRepo()).isEqualTo("org/challenge");
        assertThat(sent.getValue().getTestsSha()).isEqualTo(TESTS_SHA);
    }

    @Test
    void onlyTheComponentsTheEvaluationAtTheTestsCommitDeclaresTravelWithTheirStacks() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());
        SandboxRefactoringBaselineRunner declaring = new SandboxRefactoringBaselineRunner(client,
                new SandboxClientProperties(), new ToolchainRegistry(List.of(new JavaToolchainModule())),
                SpringContractStacks.dispatch(true,
                        (challengeId, testsSha) -> "challenge-1".equals(challengeId) && TESTS_SHA.equals(testsSha)
                                ? java.util.Optional.of(List.of("component-1")) : java.util.Optional.empty()));

        declaring.start(run(SpringContractStacks.SPRING_STACK).toBuilder()
                .composition(new CompositionDocument(CompositionDocument.VERSION, 1,
                        List.of(component("component-1", SpringContractStacks.SPRING_STACK),
                                component("component-2", SpringContractStacks.SPRING_STACK)))).build());

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(sent.capture());
        assertThat(sent.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aWebStackChallengeWithoutComponentsLayoutNeedsAComposition() {
        BaselineHandoff noLayout = runner.start(run(SpringContractStacks.SPRING_STACK));

        assertThat(noLayout.outcome().status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(noLayout.outcome().reason()).isEqualTo(SandboxRefactoringBaselineRunner.WEB_STACK_LAYOUT);
        verify(client, never()).submitExecution(any());
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotBeDeterminedIsNotSentAndSaysWhy() {
        SandboxRefactoringBaselineRunner withoutStacks = new SandboxRefactoringBaselineRunner(client,
                new SandboxClientProperties(), new ToolchainRegistry(List.of(new JavaToolchainModule())),
                SpringContractStacks.dispatch(false));

        for (BaselineHandoff handoff : List.of(
                runner.start(run(SpringContractStacks.SPRING_STACK).toBuilder()
                        .composition(compositionWithoutStacks()).build()),
                withoutStacks.start(run(SpringContractStacks.SPRING_STACK).toBuilder()
                        .composition(composition(SpringContractStacks.SPRING_STACK)).build()))) {
            assertThat(handoff.outcome().status()).isEqualTo(BaselineStatus.INVALID);
            assertThat(handoff.outcome().reason()).isEqualTo(SandboxRefactoringBaselineRunner.STACKS_UNRESOLVED);
        }
        verify(client, never()).submitExecution(any());
    }

    @Test
    void aSpringBootStarterWithComponentsLayoutUsesItsBackendComponent() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-stack").build());

        BaselineHandoff handoff = runner.start(run(SpringContractStacks.SPRING_STACK).toBuilder()
                .componentsLayout(true).build());

        assertThat(handoff.executionId()).isEqualTo("exec-stack");
        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(sent.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("api", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aChallengeWithoutAWebStackSendsExactlyWhatItSentBefore() {
        when(client.submitExecution(any())).thenReturn(SandboxExecutionResult.builder().executionId("exec-1").build());

        for (String stackId : Arrays.asList(null, SpringContractStacks.CONSOLE_STACK)) {
            assertThat(runner.start(run(stackId).toBuilder()
                    .composition(composition(SpringContractStacks.SPRING_STACK)).build()).executionId())
                    .isEqualTo("exec-1");
        }

        ArgumentCaptor<SandboxExecutionRequest> sent = ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(client, org.mockito.Mockito.times(2)).submitExecution(sent.capture());
        String key = RefactoringBaselineRunner.CORRELATION_PREFIX + BASELINE_ID;
        SandboxExecutionRequest expected = SandboxExecutionRequest.builder().attemptId(key)
                .profileId("java21-junit").studentId("teacher-1").courseId("course-1").sourceRepo("org/challenge")
                .sourceSha(TEMPLATE_SHA).testsRepo("org/challenge").testsSha(TESTS_SHA).testsPath("tests")
                .idempotencyKey(key).build();
        assertThat(sent.getAllValues()).containsOnly(expected);
    }

    private static BaselineRun run(String stackId) {
        return BaselineRun.builder().baselineId(BASELINE_ID).challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId(stackId).templateCommitSha(TEMPLATE_SHA)
                .testsCommitSha(TESTS_SHA).build();
    }

    private static CompositionDocument composition(String stackId) {
        return new CompositionDocument(CompositionDocument.VERSION, 1,
                List.of(component("component-1", stackId), component("component-2", null)));
    }

    private static CompositionDocument compositionWithoutStacks() {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(component("component-1", null)));
    }

    private static CompositionDocument.Component component(String id, String stackId) {
        return new CompositionDocument.Component(id, "java", "java21", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(), List.of(), stackId, null);
    }
}
