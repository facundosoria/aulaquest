package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.refactoring.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineRunner;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Hands the run against the starter to the remote sandbox, the same way a
 * student's solution is handed: the source is the template repository at the
 * template commit. The answer arrives later, through the sandbox events.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
public class SandboxRefactoringBaselineRunner implements RefactoringBaselineRunner {

    /** Reason of a web challenge whose component stacks cannot be determined. */
    static final String STACKS_UNRESOLVED = "The challenge declares a web stack; its starter cannot be run without "
            + "the component stacks of a publication";

    /** Reason of a sandbox that cannot be reached. */
    static final String UNAVAILABLE = "The sandbox is not available; run the starter again later";

    /** Prefix of the reason of a run the sandbox refused. */
    static final String REJECTED_PREFIX = "The sandbox refused the run: ";

    /** Reason of a web-stack challenge whose project is not under the component root. */
    static final String WEB_STACK_LAYOUT = "The challenge declares a web stack but its project is not under the "
            + "backend component root; the starter cannot run";

    /** Reason of a web-stack challenge without component-stack dispatch. */
    static final String WEB_STACK_DISPATCH = "The deployment does not dispatch component stacks; the starter "
            + "cannot run a web stack";

    /** Reason of a challenge whose stack is not a declared web stack. */
    static final String WEB_STACK_UNSUPPORTED = "The challenge stack is not a supported web stack for the starter";

    /** Reason of a web-stack challenge whose contract declares no profile. */
    static final String WEB_STACK_PROFILE = "The challenge web stack declares no Sandbox grading profile";

    /** Transport to the sandbox. */
    private final SandboxExecutionClient sandboxExecutionClient;

    /** Where the tests live inside the tests commit. */
    private final SandboxClientProperties sandboxClientProperties;

    /** Sandbox profile of each language. */
    private final ToolchainRegistry toolchains;

    /** Resolves the stack profile and component stacks of a challenge. */
    private final ComponentStackDispatch componentStacks;

    /**
     * {@inheritDoc}
     * <p>There is no publication, so a web challenge travels with the
     * component stacks of its composition and with the profile they
     * declare; when they cannot be determined it is not sent.
     */
    @Override
    @SuppressWarnings("PMD.CognitiveComplexity")
    public BaselineHandoff start(BaselineRun run) {
        if (run.getTestsCommitSha() == null || run.getTestsCommitSha().isBlank()) {
            return BaselineHandoff.ended(BaselineOutcome.invalid(BaselineOutcome.NO_TESTS));
        }
        List<ComponentStack> stacks = List.of();
        Optional<String> profileId;
        if (run.getChallengeStackId() != null && !run.getChallengeStackId().isBlank()) {
            if (!componentStacks.knowsStack(run.getChallengeStackId())) {
                return BaselineHandoff.ended(BaselineOutcome.invalid(WEB_STACK_UNSUPPORTED));
            }
            if (componentStacks.isWebChallenge(run.getChallengeStackId())) {
                if (run.isComponentsLayout()) {
                    if (!componentStacks.dispatchesComponentStacks()) {
                        return BaselineHandoff.ended(BaselineOutcome.failed(WEB_STACK_DISPATCH));
                    }
                    stacks = componentStacks.stacksOfChallenge(run.getChallengeStackId(), true);
                    profileId = componentStacks.webStackProfileOf(run.getChallengeStackId());
                    if (profileId.isEmpty()) {
                        return BaselineHandoff.ended(BaselineOutcome.invalid(WEB_STACK_PROFILE));
                    }
                } else {
                    Optional<ComponentStackDispatch.StackPlan> plan = componentStacks.planOf(
                            run.getChallengeStackId(), run.getComposition(), run.getChallengeId(),
                            run.getTestsCommitSha());
                    if (plan.isEmpty()) {
                        return BaselineHandoff.ended(run.getComposition() == null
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
            return BaselineHandoff.ended(BaselineOutcome.invalid(BaselineOutcome.NO_TOOLCHAIN));
        }
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(run.getChallengeStackId(), stacks, profileId.get())) {
            return BaselineHandoff.ended(BaselineOutcome.invalid(STACKS_UNRESOLVED));
        }
        String repository;
        try {
            RepositorySlug slug = RepositorySlug.of(run.getRepositoryUrl());
            repository = slug.owner() + "/" + slug.name();
        } catch (ProviderClientException unparseable) {
            return BaselineHandoff.ended(BaselineOutcome.failed(BaselineOutcome.BAD_REPOSITORY));
        }
        try {
            return BaselineHandoff.inFlight(sandboxExecutionClient.submitExecution(
                    request(run, profileId.get(), repository, stacks)).getExecutionId());
        } catch (SandboxRejectedException rejected) {
            log.warn("The sandbox refused the starter run {} of challenge {}: {}", run.getBaselineId(),
                    run.getChallengeId(), rejected.getMessage());
            return BaselineHandoff.ended(BaselineOutcome.failed(REJECTED_PREFIX + rejected.getMessage()));
        } catch (SandboxUnavailableException unavailable) {
            log.warn("Sandbox unavailable for the starter run {} of challenge {}", run.getBaselineId(),
                    run.getChallengeId(), unavailable);
            return BaselineHandoff.ended(BaselineOutcome.failed(UNAVAILABLE));
        }
    }

    private Optional<String> languageProfile(BaselineRun run) {
        return run.getLanguage() == null ? Optional.empty()
                : toolchains.find(run.getLanguage()).map(toolchain -> toolchain.descriptor().sandboxProfileId());
    }

    private SandboxExecutionRequest request(BaselineRun run, String profileId, String repository,
            List<ComponentStack> stacks) {
        return SandboxExecutionRequest.builder()
                .attemptId(run.correlationKey())
                .profileId(profileId)
                .studentId(orChallenge(run.getCreatorId(), run))
                .courseId(orChallenge(run.getCourseId(), run))
                .sourceRepo(repository)
                .sourceSha(run.getTemplateCommitSha())
                .testsRepo(repository)
                .testsSha(run.getTestsCommitSha())
                .testsPath(sandboxClientProperties.getTestsPath())
                .idempotencyKey(run.correlationKey())
                .componentStacks(stacks.isEmpty() ? null : stacks)
                .build();
    }

    private static String orChallenge(String value, BaselineRun run) {
        return value == null || value.isBlank() ? run.getChallengeId() : value;
    }
}
