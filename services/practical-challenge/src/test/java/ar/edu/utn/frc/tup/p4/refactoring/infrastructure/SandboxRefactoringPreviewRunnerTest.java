package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.Toolchain;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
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
import static org.mockito.Mockito.when;

class SandboxRefactoringPreviewRunnerTest {

    private static final String PREVIEW_ID = "22222222-2222-2222-2222-222222222222";

    @Test
    void registersTheSnapshotBeforeSubmittingItAndSendsTheSavedTests() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                ComponentStackDispatch.disabled(), snapshots, previews).start(run());

        assertThat(result.executionId()).isEqualTo("execution-1");
        verify(previews).recordSnapshot(java.util.UUID.fromString(PREVIEW_ID), BaselineStatus.PENDING,
                "org/drafts", "draft-sha");
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getSourceRepo()).isEqualTo("org/drafts");
        assertThat(request.getValue().getSourceSha()).isEqualTo("draft-sha");
        assertThat(request.getValue().getTestsRepo()).isEqualTo("org/challenge");
        assertThat(request.getValue().getTestsSha()).isEqualTo("saved-tests-sha");
    }

    @Test
    void aWebStackChallengeIsPreviewedWithTheStacksOfItsCompositionAndTheProfileTheyNeed() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                SpringContractStacks.dispatch(true), snapshots, previews)
                .start(RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                        .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                        .courseCohortId("cohort-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                        .challengeStackId(SpringContractStacks.SPRING_STACK)
                        .composition(composition(SpringContractStacks.SPRING_STACK))
                        .templateCommitSha("template-sha").testsCommitSha("saved-tests-sha")
                        .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build());

        assertThat(result.executionId()).isEqualTo("execution-1");
        var sent = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(sent.getValue().getComponentStacks()).containsExactly(
                new ar.edu.utn.frc.tup.p4.sandbox.ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
        assertThat(sent.getValue().getTestsRepo()).isEqualTo("org/challenge");
        assertThat(sent.getValue().getTestsSha()).isEqualTo("saved-tests-sha");
    }

    @Test
    void onlyTheComponentsTheEvaluationAtTheSavedTestsCommitDeclaresTravelWithTheirStacks() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());
        var declaring = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                SpringContractStacks.dispatch(true, (challengeId, testsSha) -> "challenge-1".equals(challengeId)
                        && "saved-tests-sha".equals(testsSha) ? Optional.of(List.of("component-1"))
                        : Optional.empty()), snapshots, previews);
        var twoComponents = new ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument(
                ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VERSION, 1,
                List.of(component(SpringContractStacks.SPRING_STACK), secondComponent()));

        declaring.start(RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                .courseCohortId("cohort-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .challengeStackId(SpringContractStacks.SPRING_STACK).composition(twoComponents)
                .templateCommitSha("template-sha").testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build());

        var sent = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(sent.capture());
        assertThat(sent.getValue().getComponentStacks()).containsExactly(
                new ar.edu.utn.frc.tup.p4.sandbox.ComponentStack("component-1", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aWebStackChallengeWithoutComponentsLayoutNeedsAComposition() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        var runner = new SandboxRefactoringPreviewRunner(sandbox, mock(SandboxClientProperties.class),
                mock(ToolchainRegistry.class), SpringContractStacks.dispatch(true), snapshots,
                mock(RefactoringPreviewRepository.class));

        var result = runner.start(RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId(SpringContractStacks.SPRING_STACK)
                .testsCommitSha("saved-tests-sha").build());

        assertThat(result.outcome().status()).isEqualTo(BaselineStatus.FAILED);
        assertThat(result.outcome().reason()).isEqualTo(SandboxRefactoringPreviewRunner.WEB_STACK_LAYOUT);
        verify(sandbox, never()).submitExecution(any());
        verify(snapshots, never()).publish(any());
    }

    @Test
    void aWebStackChallengeWhoseStacksCannotBeDeterminedIsNotPreviewedAndSaysWhy() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        var runner = new SandboxRefactoringPreviewRunner(sandbox, mock(SandboxClientProperties.class),
                mock(ToolchainRegistry.class), SpringContractStacks.dispatch(true), snapshots,
                mock(RefactoringPreviewRepository.class));
        var withoutStacks = RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId(SpringContractStacks.SPRING_STACK)
                .testsCommitSha("saved-tests-sha").composition(compositionWithoutStacks()).build();

        var result = runner.start(withoutStacks);

        assertThat(result.outcome().status()).isEqualTo(BaselineStatus.INVALID);
        assertThat(result.outcome().reason()).isEqualTo(SandboxRefactoringPreviewRunner.STACKS_UNRESOLVED);
        verify(sandbox, never()).submitExecution(any());
        verify(snapshots, never()).publish(any());
    }

    @Test
    void aSpringBootPreviewWithComponentsLayoutUsesItsBackendComponent() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-stack").build());
        RefactoringPreviewRun run = RefactoringPreviewRun.builder().previewId(PREVIEW_ID)
                .challengeId("challenge-1").repositoryUrl("https://github.com/org/challenge")
                .courseId("course-1").courseCohortId("cohort-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).challengeStackId(SpringContractStacks.SPRING_STACK)
                .componentsLayout(true).templateCommitSha("template-sha").testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, mock(ToolchainRegistry.class),
                SpringContractStacks.dispatch(true), snapshots, previews).start(run);

        assertThat(result.executionId()).isEqualTo("execution-stack");
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getProfileId()).isEqualTo("java21-spring");
        assertThat(request.getValue().getComponentStacks()).containsExactly(
                new ar.edu.utn.frc.tup.p4.sandbox.ComponentStack("api", SpringContractStacks.SPRING_STACK));
    }

    @Test
    void aStackThatIsNotDeclaredFailsClosed() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        RefactoringPreviewRun run = RefactoringPreviewRun.builder().previewId(PREVIEW_ID)
                .challengeId("challenge-1").repositoryUrl("https://github.com/org/challenge")
                .courseId("course-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .challengeStackId("unknown-stack").componentsLayout(true).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, mock(SandboxClientProperties.class),
                mock(ToolchainRegistry.class), SpringContractStacks.dispatch(true),
                mock(RefactoringPreviewSnapshotStore.class), mock(RefactoringPreviewRepository.class)).start(run);

        assertThat(result.outcome().reason()).isEqualTo(SandboxRefactoringPreviewRunner.WEB_STACK_UNSUPPORTED);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aSpringBootChallengeFailsClosedWhenComponentStacksAreDisabled() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        RefactoringPreviewRun run = RefactoringPreviewRun.builder().previewId(PREVIEW_ID)
                .challengeId("challenge-1").repositoryUrl("https://github.com/org/challenge")
                .courseId("course-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .challengeStackId(SpringContractStacks.SPRING_STACK).componentsLayout(true)
                .testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, mock(SandboxClientProperties.class),
                mock(ToolchainRegistry.class), SpringContractStacks.dispatch(false),
                mock(RefactoringPreviewSnapshotStore.class), mock(RefactoringPreviewRepository.class)).start(run);

        assertThat(result.outcome().reason()).isEqualTo(SandboxRefactoringPreviewRunner.WEB_STACK_DISPATCH);
        verify(sandbox, never()).submitExecution(any());
    }

    @Test
    void aChallengeWithoutAWebStackSendsExactlyWhatItSentBefore() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-1").build());

        new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains, SpringContractStacks.dispatch(true),
                snapshots, previews).start(run().toBuilder()
                .composition(composition(SpringContractStacks.SPRING_STACK)).build());

        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        String key = RefactoringPreviewRunner.CORRELATION_PREFIX + PREVIEW_ID;
        assertThat(request.getValue()).isEqualTo(SandboxExecutionRequest.builder().attemptId(key)
                .profileId("java-junit").studentId("teacher-1").courseId("course-1").sourceRepo("org/drafts")
                .sourceSha("draft-sha").testsRepo("org/challenge").testsSha("saved-tests-sha").testsPath("tests")
                .idempotencyKey(key).build());
    }

    @Test
    void aDraftPreviewSendsTheDraftTestsCommitInsteadOfTheSavedOne() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        var layout = ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout.INSTANCE;
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchains.layoutOf(ProgrammingLanguage.JAVA)).thenReturn(layout);
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publishDraft(any(), any())).thenReturn(new RefactoringPreviewSnapshotStore.DraftSnapshots(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-source-sha"),
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-tests-sha")));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-2").build());
        var files = List.of(
                new WorkspaceFile(layout.projectDescriptor(), "descriptor"),
                new WorkspaceFile(layout.mainSource(), "class Main {}"),
                new WorkspaceFile(layout.hiddenTestsRoot() + "/ChangedTest.java", "unsaved test"),
                new WorkspaceFile("tests/grading.yml", "grading"),
                new WorkspaceFile("tests/refactoring.yml", "schema_version: 1\ntype: REFACTORING\n"
                        + "behavior:\n  require_all_regression_tests_pass: true\nmaintainability:\n"
                        + "  require_improvement: true\n  complexity:\n    min_improvement_pct: 10\n"
                        + "  style:\n    max_regression_pct: 0\n"));
        var draftRun = RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                .courseCohortId("cohort-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .templateCommitSha("template-sha").testsCommitSha("saved-tests-sha")
                .testSource(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT).files(files).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                ComponentStackDispatch.disabled(), snapshots, previews)
                .start(draftRun);

        assertThat(result.executionId()).isEqualTo("execution-2");
        verify(snapshots, never()).publish(any());
        var request = org.mockito.ArgumentCaptor.forClass(SandboxExecutionRequest.class);
        verify(sandbox).submitExecution(request.capture());
        assertThat(request.getValue().getSourceSha()).isEqualTo("draft-source-sha");
        assertThat(request.getValue().getTestsRepo()).isEqualTo("org/drafts");
        assertThat(request.getValue().getTestsSha()).isEqualTo("draft-tests-sha");
    }

    @Test
    void aDraftPreviewPublishesThePrivateTestOfTheBackendComponent() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        var layout = ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout.INSTANCE;
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchains.layoutOf(ProgrammingLanguage.JAVA)).thenReturn(layout);
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publishDraft(any(), any())).thenReturn(new RefactoringPreviewSnapshotStore.DraftSnapshots(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-source-sha"),
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-tests-sha")));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(1);
        when(sandbox.submitExecution(any())).thenReturn(SandboxExecutionResult.builder()
                .executionId("execution-2").build());
        var files = List.of(
                new WorkspaceFile("components/api/" + layout.projectDescriptor(), "descriptor"),
                new WorkspaceFile("components/api/" + layout.mainSource(), "class Main {}"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/ChangedTest.java",
                        "unsaved test"),
                new WorkspaceFile("tests/grading.yml", "grading"),
                new WorkspaceFile("tests/refactoring.yml", "schema_version: 1\ntype: REFACTORING\n"
                        + "behavior:\n  require_all_regression_tests_pass: true\nmaintainability:\n"
                        + "  require_improvement: true\n  complexity:\n    min_improvement_pct: 10\n"
                        + "  style:\n    max_regression_pct: 0\n"));
        var draftRun = RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                .courseCohortId("cohort-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .backendRoot("components/api").templateCommitSha("template-sha")
                .testsCommitSha("saved-tests-sha")
                .testSource(ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT).files(files).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                ComponentStackDispatch.disabled(), snapshots, previews).start(draftRun);

        assertThat(result.executionId()).isEqualTo("execution-2");
        var draft = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringDraftSnapshot.class);
        verify(snapshots).publishDraft(any(), draft.capture());
        assertThat(draft.getValue().tests()).extracting(WorkspaceFile::path)
                .contains("tests/components/api/src/test/java/ar/edu/utn/hidden/ChangedTest.java");
    }

    @Test
    void refusesToSubmitWhenAnotherSnapshotWasAlreadyRegistered() {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        when(properties.getTestsPath()).thenReturn("tests");
        when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "other-sha"));
        when(previews.recordSnapshot(any(), any(), any(), any())).thenReturn(0);

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                ComponentStackDispatch.disabled(), snapshots, previews)
                .start(run());

        assertThat(result.outcome()).isNotNull();
        verify(sandbox, never()).submitExecution(any());
    }

    private static RefactoringPreviewRun run() {
        return RefactoringPreviewRun.builder().previewId(PREVIEW_ID).challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1")
                .courseCohortId("cohort-1").creatorId("teacher-1").language(ProgrammingLanguage.JAVA)
                .templateCommitSha("template-sha").testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();
    }

    private static ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument composition(String stackId) {
        return new ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument(
                ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VERSION, 1,
                List.of(component(stackId)));
    }

    private static ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument compositionWithoutStacks() {
        return new ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument(
                ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VERSION, 1, List.of(component(null)));
    }

    private static ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component component(String stackId) {
        return new ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component("component-1", "java",
                "java21", ar.edu.utn.frc.tup.p4.enums.ExecutionFunction.BACKEND,
                ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(),
                List.of(), stackId, null);
    }

    private static ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component secondComponent() {
        return new ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component("component-2", "java",
                "java21", ar.edu.utn.frc.tup.p4.enums.ExecutionFunction.BACKEND,
                ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode.HTTP_SERVICE, ".", List.of(), List.of(),
                List.of(), SpringContractStacks.SPRING_STACK, null);
    }

    @ParameterizedTest
    @EnumSource(PreviewFailureStage.class)
    void classifiesFailuresByStageWithoutExposingExceptionDetails(PreviewFailureStage stage) {
        SandboxExecutionClient sandbox = mock(SandboxExecutionClient.class);
        SandboxClientProperties properties = mock(SandboxClientProperties.class);
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        Toolchain toolchain = mock(Toolchain.class);
        RefactoringPreviewSnapshotStore snapshots = mock(RefactoringPreviewSnapshotStore.class);
        RefactoringPreviewRepository previews = mock(RefactoringPreviewRepository.class);
        when(toolchains.find(ProgrammingLanguage.JAVA)).thenReturn(Optional.of(toolchain));
        when(toolchain.descriptor()).thenReturn(new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainDescriptor(
                java.util.Set.of("java"), "Main.java", "java-junit", "java-image"));
        lenient().when(properties.getTestsPath()).thenReturn("tests");
        lenient().when(snapshots.publish(any())).thenReturn(
                new RefactoringPreviewSnapshotStore.Snapshot("org/drafts", "draft-sha"));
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
        RefactoringPreviewRun run = RefactoringPreviewRun.builder()
                .previewId("11111111-1111-1111-1111-111111111111").challengeId("challenge-1")
                .repositoryUrl("https://github.com/org/challenge").courseId("course-1").creatorId("teacher-1")
                .language(ProgrammingLanguage.JAVA).testsCommitSha("saved-tests-sha")
                .files(List.of(new WorkspaceFile("Main.java", "class Main {}"))).build();

        var result = new SandboxRefactoringPreviewRunner(sandbox, properties, toolchains,
                ComponentStackDispatch.disabled(), snapshots, previews).start(run);

        assertThat(result.executionId()).isNull();
        assertThat(result.outcome().reason()).isEqualTo(stage.reason()).doesNotContain("private diagnostics");
        if (stage != PreviewFailureStage.SANDBOX_DISPATCH) {
            verify(sandbox, never()).submitExecution(any());
        }
    }
}
