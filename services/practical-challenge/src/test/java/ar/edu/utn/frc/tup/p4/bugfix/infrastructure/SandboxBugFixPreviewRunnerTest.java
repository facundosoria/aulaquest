package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.Toolchain;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.InvalidDataAccessApiUsageException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SandboxBugFixPreviewRunnerTest {

    private static BugFixPreviewRun webRun(String stackId) {
        return BugFixPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                .creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .challengeStackId(stackId).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();
    }

    private static CompositionDocument composition(String stackId) {
        return new CompositionDocument(CompositionDocument.VERSION, 1, List.of(new CompositionDocument.Component(
                "component-1", "java", "java21", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "components/component-1", List.of(), List.of(), List.of(), stackId, null)));
    }

    private static SandboxBugFixPreviewRunner runner(SandboxExecutionClient sandbox, boolean dispatchesStacks,
            BugFixPreviewSnapshotStore snapshots, BugFixPreviewRepository previews) {
        return new SandboxBugFixPreviewRunner(sandbox, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())),
                SpringContractStacks.dispatch(dispatchesStacks), snapshots, previews);
    }

    @Test
    void aWebStackChallengeSendsTheStacksOfItsCompositionAndTheProfileTheyNeed() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(snapshots.publish(any())).thenReturn(new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        var result = runner(sandbox, true, snapshots, previews).start(webRun(SpringContractStacks.SPRING_STACK)
                .toBuilder().composition(composition(SpringContractStacks.SPRING_STACK)).build());

        assertThat(result.executionId()).isEqualTo("execution-1");
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(request.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void onlyTheComponentsTheEvaluationAtTheSavedTestsCommitDeclaresTravelWithTheirStacks() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(snapshots.publish(any())).thenReturn(new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());
        SandboxBugFixPreviewRunner declaring = new SandboxBugFixPreviewRunner(sandbox, new SandboxClientProperties(),
                new ToolchainRegistry(List.of(new JavaToolchainModule())), SpringContractStacks.dispatch(true,
                        (challengeId, testsSha) -> "challenge-1".equals(challengeId)
                                && "saved-tests-sha".equals(testsSha)
                                ? Optional.of(List.of("component-1")) : Optional.empty()), snapshots, previews);

        declaring.start(webRun(SpringContractStacks.SPRING_STACK).toBuilder()
                .composition(new CompositionDocument(CompositionDocument.VERSION, 1, List.of(
                        new CompositionDocument.Component("component-1", "java", "java21", ExecutionFunction.BACKEND,
                                ExecutionMode.HTTP_SERVICE, "components/component-1", List.of(), List.of(),
                                List.of(), SpringContractStacks.SPRING_STACK, null),
                        new CompositionDocument.Component("component-2", "java", "java21", ExecutionFunction.BACKEND,
                                ExecutionMode.HTTP_SERVICE, "components/component-2", List.of(), List.of(),
                                List.of(), SpringContractStacks.SPRING_STACK, null)))).build());

        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotBeDeterminedIsNotPreviewedAndSaysWhy() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        BugFixPreviewRun noComposition = webRun(SpringContractStacks.SPRING_STACK);
        BugFixPreviewRun withStacks = noComposition.toBuilder()
                .composition(composition(SpringContractStacks.SPRING_STACK)).build();

        for (var result : List.of(runner(sandbox, true, snapshots, previews).start(noComposition),
                runner(sandbox, false, snapshots, previews).start(withStacks))) {
            assertThat(result.executionId()).isNull();
            assertThat(result.outcome().reason()).isEqualTo(SandboxBugFixPreviewRunner.STACKS_UNRESOLVED);
        }
        verifyNoInteractions(sandbox, snapshots, previews);
    }

    @Test
    void aChallengeWithoutAWebStackIsPreviewedExactlyAsBefore() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(snapshots.publish(any())).thenReturn(new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        for (String stackId : java.util.Arrays.asList(null, SpringContractStacks.CONSOLE_STACK)) {
            runner(sandbox, true, snapshots, previews).start(webRun(stackId).toBuilder()
                    .composition(composition(SpringContractStacks.SPRING_STACK)).build());
        }

        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox, org.mockito.Mockito.times(2)).submitExecution(request.capture());
        assertThat(request.getAllValues()).allSatisfy(sent -> {
            assertThat(sent.getProfileId()).isEqualTo("java21-junit");
            assertThat(sent.getComponentStacks()).isNullOrEmpty();
        });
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
    void aConsoleChallengeWhoseCompositionGradesAFrontendSendsItsStackWithTheLanguageProfile() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(snapshots.publish(any())).thenReturn(new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        runner(sandbox, true, snapshots, previews).start(webRun(null).toBuilder()
                .composition(consoleWithGradedFrontend()).build());

        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-junit");
        assertThat(request.getValue().getComponentStacks())
                .containsExactly(new ComponentStack("web", SpringContractStacks.TYPESCRIPT_FRONTEND_STACK));
    }

    @Test
    void aGradedFrontendInADeploymentThatSendsNoStacksIsNotPreviewedAsABackendAlone() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);

        var result = runner(sandbox, false, snapshots, previews).start(webRun(null).toBuilder()
                .composition(consoleWithGradedFrontend()).build());

        assertThat(result.executionId()).isNull();
        assertThat(result.outcome().reason()).isEqualTo(SandboxBugFixPreviewRunner.COMPONENT_STACKS_UNRESOLVED);
        verifyNoInteractions(sandbox, snapshots, previews);
    }

    @Test
    void sendsPreviewCommitAsSourceAndSavedTestCommitAsTests() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());
        BugFixPreviewRun run = BugFixPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxBugFixPreviewRunner(sandbox, properties, toolchains, ComponentStackDispatch.disabled(),
                snapshots, previews)
                .start(run);

        assertThat(result.executionId()).isEqualTo("execution-1");
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getSourceRepo()).isEqualTo("org/drafts");
        assertThat(request.getValue().getSourceSha()).isEqualTo("draft-sha");
        assertThat(request.getValue().getTestsRepo()).isEqualTo("org/challenge");
        assertThat(request.getValue().getTestsSha()).isEqualTo("saved-tests-sha");
        verify(previews).recordSnapshot(java.util.UUID.fromString(run.getPreviewId()),
                BugFixPreviewStatus.PENDING, "org/drafts", "draft-sha");
    }

    @Test
    void refusesToSubmitWhenAnotherSnapshotWasAlreadyRegistered() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "other-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(0);
        BugFixPreviewRun run = BugFixPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxBugFixPreviewRunner(sandbox, properties, toolchains, ComponentStackDispatch.disabled(),
                snapshots, previews)
                .start(run);

        assertThat(result.outcome()).isNotNull();
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void sendsDraftTestsCommitInsteadOfTheSavedOne() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(snapshots.publishDraft(any())).thenReturn(new BugFixPreviewSnapshotStore.DraftSnapshots(
                new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "source-sha"),
                new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "tests-sha")));
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());
        BugFixPreviewRun run = BugFixPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testSource(PreviewTestSource.DRAFT)
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxBugFixPreviewRunner(sandbox, properties, toolchains, ComponentStackDispatch.disabled(),
                snapshots, previews).start(run);

        assertThat(result.executionId()).isEqualTo("execution-1");
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getSourceSha()).isEqualTo("source-sha");
        assertThat(request.getValue().getTestsRepo()).isEqualTo("org/drafts");
        assertThat(request.getValue().getTestsSha()).isEqualTo("tests-sha");
        verify(snapshots, never()).publish(any());
    }

    @ParameterizedTest
    @EnumSource(PreviewFailureStage.class)
    void classifiesFailuresByStageWithoutExposingExceptionDetails(PreviewFailureStage stage) {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        BugFixPreviewSnapshotStore snapshots = mock(BugFixPreviewSnapshotStore.class);
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        lenient().when(properties.getTestsPath()).thenReturn("tests");
        lenient().when(snapshots.publish(any())).thenReturn(
                new BugFixPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        lenient().when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        switch (stage) {
            case GIT_CONFIGURATION -> doThrow(new WorkspaceNotConfiguredException("private diagnostics"))
                    .when(snapshots).publish(any());
            case SNAPSHOT_CREATION -> doThrow(new IllegalStateException("private diagnostics"))
                    .when(snapshots).publish(any());
            case SNAPSHOT_PERSISTENCE -> doThrow(new InvalidDataAccessApiUsageException("private diagnostics"))
                    .when(previews).recordSnapshot(any(), any(), any(), any());
            case SANDBOX_DISPATCH -> doThrow(new SandboxRejectedException("private diagnostics"))
                    .when(sandbox).submitExecution(any());
        }
        BugFixPreviewRun run = BugFixPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxBugFixPreviewRunner(sandbox, properties, toolchains, ComponentStackDispatch.disabled(),
                snapshots, previews).start(run);

        assertThat(result.executionId()).isNull();
        assertThat(result.outcome().reason()).isEqualTo(stage.reason()).doesNotContain("private diagnostics");
        if (stage != PreviewFailureStage.SANDBOX_DISPATCH) {
            verify(sandbox, never()).submitExecution(any());
        }
    }
}
