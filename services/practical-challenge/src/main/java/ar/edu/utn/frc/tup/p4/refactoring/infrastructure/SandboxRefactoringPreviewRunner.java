package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringDraftSnapshot;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewHandoff;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Hands a draft preview to the remote sandbox. */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
public class SandboxRefactoringPreviewRunner implements RefactoringPreviewRunner {

    /** Reason of a web challenge whose component stacks cannot be determined. */
    static final String STACKS_UNRESOLVED = "The challenge declares a web stack; a preview cannot run it without "
            + "the component stacks of a publication";

    /** Reason of a web-stack challenge whose project is not under the component root. */
    static final String WEB_STACK_LAYOUT = "The challenge declares a web stack but its project is not under the "
            + "backend component root; the preview cannot run it";

    /** Reason of a web-stack challenge without component-stack dispatch. */
    static final String WEB_STACK_DISPATCH = "The deployment does not dispatch component stacks; the preview "
            + "cannot run a web stack";

    /** Reason of a challenge whose stack is not a declared web stack. */
    static final String WEB_STACK_UNSUPPORTED = "The challenge stack is not a supported web stack for a preview";

    /** Reason of a web-stack challenge whose contract declares no profile. */
    static final String WEB_STACK_PROFILE = "The challenge web stack declares no Sandbox grading profile";

    /** Transport to the sandbox. */
    private final SandboxExecutionClient sandboxExecutionClient;

    /** Where the tests live inside the tests commit. */
    private final SandboxClientProperties sandboxClientProperties;

    /** Sandbox profile of each language. */
    private final ToolchainRegistry toolchains;

    /** Resolves stack profile and component stacks without a publication. */
    private final ComponentStackDispatch componentStacks;

    /** Private snapshots of the editor draft. */
    private final RefactoringPreviewSnapshotStore snapshots;

    /** Preview rows, where the snapshot is committed before the handoff. */
    private final RefactoringPreviewRepository previews;

    /**
     * {@inheritDoc}
     * <p>There is no publication, so a web challenge travels with the
     * component stacks of its composition and with the profile they
     * declare; when they cannot be determined it is not sent.
     */
    @Override
    @SuppressWarnings("PMD.CognitiveComplexity")
    public RefactoringPreviewHandoff start(RefactoringPreviewRun run) {
        boolean draft = run.getTestSource() == PreviewTestSource.DRAFT;
        if (!draft && (run.getTestsCommitSha() == null || run.getTestsCommitSha().isBlank())) {
            return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid("The challenge has no hidden tests to run"));
        }
        List<ComponentStack> stacks = List.of();
        Optional<String> profileId;
        if (run.getChallengeStackId() != null && !run.getChallengeStackId().isBlank()) {
            if (!componentStacks.knowsStack(run.getChallengeStackId())) {
                return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid(WEB_STACK_UNSUPPORTED));
            }
            if (componentStacks.isWebChallenge(run.getChallengeStackId())) {
                if (run.isComponentsLayout()) {
                    if (!componentStacks.dispatchesComponentStacks()) {
                        return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(WEB_STACK_DISPATCH));
                    }
                    stacks = componentStacks.stacksOfChallenge(run.getChallengeStackId(), true);
                    profileId = componentStacks.webStackProfileOf(run.getChallengeStackId());
                    if (profileId.isEmpty()) {
                        return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid(WEB_STACK_PROFILE));
                    }
                } else {
                    // A draft is graded with the evaluation among
                    // its files, saved tests with the one at
                    // their commit.
                    Optional<ComponentStackDispatch.StackPlan> plan = draft
                            ? componentStacks.planOf(run.getChallengeStackId(), run.getComposition(), run.getFiles())
                            : componentStacks.planOf(run.getChallengeStackId(), run.getComposition(),
                                    run.getChallengeId(), run.getTestsCommitSha());
                    if (plan.isEmpty()) {
                        return RefactoringPreviewHandoff.ended(run.getComposition() == null
                                ? BaselineOutcome.failed(WEB_STACK_LAYOUT)
                                : BaselineOutcome.invalid(STACKS_UNRESOLVED));
                    }
                    stacks = plan.get().stacks();
                    profileId = Optional.of(plan.get().profileId());
                }
            } else {
                profileId = languageProfile(run);
            }
        } else {
            profileId = languageProfile(run);
        }
        if (profileId.isEmpty()) {
            return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid(
                    "No toolchain runs the language of the challenge"));
        }
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(run.getChallengeStackId(), stacks, profileId.get())) {
            return RefactoringPreviewHandoff.ended(BaselineOutcome.invalid(STACKS_UNRESOLVED));
        }
        PreviewFailureStage stage = PreviewFailureStage.SNAPSHOT_CREATION;
        try {
            RefactoringPreviewSnapshotStore.Snapshot source;
            String testsRepo;
            String testsSha;
            if (draft) {
                var published = snapshots.publishDraft(run, RefactoringDraftSnapshot.of(
                        toolchains.layoutOf(run.getLanguage()), run.getBackendRoot(), run.getFiles()));
                source = published.source();
                testsRepo = published.tests().repository();
                testsSha = published.tests().commitSha();
            } else {
                RepositorySlug tests = RepositorySlug.of(run.getRepositoryUrl());
                testsRepo = tests.owner() + "/" + tests.name();
                testsSha = run.getTestsCommitSha();
                source = snapshots.publish(run);
            }
            stage = PreviewFailureStage.SNAPSHOT_PERSISTENCE;
            if (previews.recordSnapshot(UUID.fromString(run.getPreviewId()), BaselineStatus.PENDING,
                    source.repository(), source.commitSha()) == 0) {
                log.warn("Preview snapshot registration refused preview_id={} challenge_id={} stage={}",
                        run.getPreviewId(), run.getChallengeId(), stage);
                return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(
                        stage.reason()));
            }
            stage = PreviewFailureStage.SANDBOX_DISPATCH;
            return RefactoringPreviewHandoff.inFlight(sandboxExecutionClient.submitExecution(
                    SandboxExecutionRequest.builder()
                            .attemptId(run.correlationKey())
                            .profileId(profileId.get())
                            .studentId(orChallenge(run.getCreatorId(), run))
                            .courseId(orChallenge(run.getCourseId(), run))
                            .sourceRepo(source.repository())
                            .sourceSha(source.commitSha())
                            .testsRepo(testsRepo)
                            .testsSha(testsSha)
                            .testsPath(sandboxClientProperties.getTestsPath())
                            .idempotencyKey(run.correlationKey())
                            .componentStacks(stacks.isEmpty() ? null : stacks)
                            .build()).getExecutionId());
        } catch (RuntimeException failure) {
            stage = PreviewFailureStage.refine(stage, failure);
            log.warn("Preview failed preview_id={} challenge_id={} stage={}",
                    run.getPreviewId(), run.getChallengeId(), stage, failure);
            return RefactoringPreviewHandoff.ended(BaselineOutcome.failed(stage.reason()));
        }
    }

    private Optional<String> languageProfile(RefactoringPreviewRun run) {
        return run.getLanguage() == null ? Optional.empty()
                : toolchains.find(run.getLanguage()).map(toolchain -> toolchain.descriptor().sandboxProfileId());
    }

    private static String orChallenge(String value, RefactoringPreviewRun run) {
        return value == null || value.isBlank() ? run.getChallengeId() : value;
    }
}
