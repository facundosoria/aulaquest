package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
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

/** Dispatches private editor snapshots to the production sandbox. */
@SuppressWarnings("PMD.CommentSize")
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
public class SandboxBugFixPreviewRunner implements BugFixPreviewRunner {

    /**
     * Reason of a web challenge whose component stacks cannot be determined. The Sandbox grades a service only with
     * its component stacks, so a preview that cannot send them would be graded as a console.
     */
    static final String STACKS_UNRESOLVED = "The challenge declares a web stack; a preview cannot run it without "
            + "the component stacks of its composition";

    /** Remote sandbox execution client. */
    private final SandboxExecutionClient sandbox;
    /** Sandbox request configuration. */
    private final SandboxClientProperties properties;
    /** Language runtime profiles. */
    private final ToolchainRegistry toolchains;
    /** Reason of a graded component with its own stack in a deployment that does not send component stacks. */
    static final String COMPONENT_STACKS_UNRESOLVED = "The composition grades a component with its own stack; a "
            + "preview cannot run it without the component stacks";

    /** Tells whether the challenge declares a web stack. */
    private final ComponentStackDispatch componentStacks;
    /** Private Git snapshots of editor files. */
    private final BugFixPreviewSnapshotStore snapshots;
    /** Preview rows, where the snapshot is committed before the handoff. */
    private final BugFixPreviewRepository previews;

    /** {@inheritDoc} */
    @Override
    public BugFixPreviewHandoff start(BugFixPreviewRun run) {
        boolean draft = run.getTestSource() == PreviewTestSource.DRAFT;
        if (!draft && (run.getTestsCommitSha() == null || run.getTestsCommitSha().isBlank())) {
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed("The challenge has no saved tests"));
        }
        // There is no publication, so a web challenge travels with the component stacks of its composition and with
        // the profile they declare; when they cannot be determined it is not sent.
        boolean web = componentStacks.isWebChallenge(run.getChallengeStackId());
        // A draft is tested with its own evaluation, which is among its files; saved tests with the one at their commit.
        Optional<ComponentStackDispatch.StackPlan> plan = draft
                ? componentStacks.planOf(run.getChallengeStackId(), run.getComposition(), run.getFiles())
                : componentStacks.planOf(run.getChallengeStackId(), run.getComposition(), run.getChallengeId(),
                        run.getTestsCommitSha());
        if (web && plan.isEmpty()) {
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed(STACKS_UNRESOLVED));
        }
        Optional<String> languageProfile = languageProfileOf(run);
        if (languageProfile.isEmpty()) {
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed("No toolchain runs this language"));
        }
        // A console challenge whose composition grades a frontend with its own stack travels with that stack too.
        Optional<List<ComponentStack>> declared = declaredStacksOf(run, draft, web);
        if (declared.filter(List::isEmpty).isPresent()) {
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed(COMPONENT_STACKS_UNRESOLVED));
        }
        String profile = plan.map(ComponentStackDispatch.StackPlan::profileId).orElseGet(languageProfile::get);
        List<ComponentStack> stacks = plan.map(ComponentStackDispatch.StackPlan::stacks)
                .orElseGet(() -> declared.orElse(List.of()));
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(run.getChallengeStackId(), stacks, profile)) {
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed(STACKS_UNRESOLVED));
        }
        PreviewFailureStage stage = PreviewFailureStage.SNAPSHOT_CREATION;
        try {
            BugFixPreviewSnapshotStore.Snapshot source;
            String testsRepo;
            String testsSha;
            if (draft) {
                BugFixPreviewSnapshotStore.DraftSnapshots published = snapshots.publishDraft(run);
                source = published.source();
                testsRepo = published.tests().repository();
                testsSha = published.tests().commitSha();
            } else {
                testsRepo = slug(run.getRepositoryUrl());
                testsSha = run.getTestsCommitSha();
                source = snapshots.publish(run);
            }
            stage = PreviewFailureStage.SNAPSHOT_PERSISTENCE;
            if (previews.recordSnapshot(UUID.fromString(run.getPreviewId()), BugFixPreviewStatus.PENDING,
                    source.repository(), source.commitSha()) == 0) {
                log.warn("Preview snapshot registration refused preview_id={} challenge_id={} stage={}",
                        run.getPreviewId(), run.getChallengeId(), stage);
                return BugFixPreviewHandoff.ended(BaselineOutcome.failed(
                        stage.reason()));
            }
            SandboxExecutionRequest request = SandboxExecutionRequest.builder()
                    .attemptId(run.correlationKey()).profileId(profile)
                    .studentId(valueOr(run.getCreatorId(), run.getChallengeId()))
                    .courseId(valueOr(run.getCourseId(), run.getChallengeId()))
                    .sourceRepo(source.repository()).sourceSha(source.commitSha())
                    .testsRepo(testsRepo).testsSha(testsSha)
                    .testsPath(properties.getTestsPath()).idempotencyKey(run.correlationKey())
                    .componentStacks(stacks.isEmpty() ? null : stacks).build();
            stage = PreviewFailureStage.SANDBOX_DISPATCH;
            return BugFixPreviewHandoff.inFlight(sandbox.submitExecution(request).getExecutionId());
        } catch (RuntimeException failure) {
            stage = PreviewFailureStage.refine(stage, failure);
            log.warn("Preview failed preview_id={} challenge_id={} stage={}",
                    run.getPreviewId(), run.getChallengeId(), stage, failure);
            return BugFixPreviewHandoff.ended(BaselineOutcome.failed(stage.reason()));
        }
    }

    /**
     * Normalizes a repository reference to {@code owner/name}.
     *
     * @param value repository URL or slug
     * @return the owner and name joined by a slash
     */
    private static String slug(String value) {
        RepositorySlug slug = RepositorySlug.of(value);
        return slug.owner() + "/" + slug.name();
    }

    /**
     * Returns a value or, when it is null or blank, the fallback.
     *
     * @param value the preferred value
     * @param fallback what to use instead
     * @return the value or the fallback
     */
    private static String valueOr(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * The Sandbox profile of the language of the run.
     * @param run the preview run
     * @return the profile, empty when the run names no language or no toolchain runs it
     */
    private Optional<String> languageProfileOf(BugFixPreviewRun run) {
        return run.getLanguage() == null ? Optional.empty()
                : toolchains.find(run.getLanguage()).map(toolchain -> toolchain.descriptor().sandboxProfileId());
    }

    /**
     * The stacks a console challenge travels with because its composition gives a component a stack of its own.
     * @param run the preview run
     * @param draft whether the tests are the files of the draft, read with the evaluation among them; saved tests
     *        are read with the evaluation at their commit
     * @param web whether the challenge has a web stack, which travels with its own plan
     * @return empty when no such stack travels; an empty list when the run must not be sent
     */
    private Optional<List<ComponentStack>> declaredStacksOf(BugFixPreviewRun run, boolean draft, boolean web) {
        if (web) {
            return Optional.empty();
        }
        return draft ? componentStacks.declaredStacksOf(run.getComposition(), run.getFiles())
                : componentStacks.declaredStacksOf(run.getComposition(), run.getChallengeId(),
                        run.getTestsCommitSha());
    }
}
