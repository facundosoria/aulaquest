package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineHandoff;
import ar.edu.utn.frc.tup.p4.bugfix.application.BaselineRun;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineRunner;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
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
 * Hands the run against the original code to the remote sandbox, the same way
 * a student's solution is handed: the source is the template repository at the
 * template commit instead of the student's repository at the delivered one. The
 * answer arrives later, through the sandbox events.
 */
@SuppressWarnings("PMD.CommentSize")
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@RequiredArgsConstructor
public class SandboxBugFixBaselineRunner implements BugFixBaselineRunner {

    /** Reason of a challenge without hidden tests. */
    static final String NO_TESTS = "The challenge has no hidden tests to run";

    /** Reason of a language no toolchain serves. */
    static final String NO_TOOLCHAIN = "No toolchain runs the language of the challenge";

    /** Reason of a repository that is not a valid reference. */
    static final String BAD_REPOSITORY = "The template repository of the challenge is not a valid reference";

    /** Reason of a sandbox that cannot be reached. */
    static final String UNAVAILABLE = "The sandbox is not available; run the original code again later";

    /**
     * Reason of a web challenge whose component stacks cannot be determined. The Sandbox grades a service only with
     * its component stacks, so a run that cannot send them would be graded as a console.
     */
    static final String STACKS_UNRESOLVED = "The challenge declares a web stack; its original code cannot be run "
            + "without the component stacks of its composition";

    /** Prefix of the reason of a run the sandbox refused. */
    static final String REJECTED_PREFIX = "The sandbox refused the run: ";

    /** Transport to the sandbox. */
    private final SandboxExecutionClient sandboxExecutionClient;

    /** Where the tests live inside the tests commit. */
    private final SandboxClientProperties sandboxClientProperties;

    /** Sandbox profile of each language. */
    private final ToolchainRegistry toolchains;

    /**
     * Reason of a console challenge whose composition gives a component its own stack (a graded frontend) in a
     * deployment that does not send component stacks: the run would grade the backend alone.
     */
    static final String COMPONENT_STACKS_UNRESOLVED = "The composition grades a component with its own stack; its "
            + "original code cannot be run without the component stacks";

    /** Tells whether the challenge declares a web stack. */
    private final ComponentStackDispatch componentStacks;

    /**
     * {@inheritDoc}
     * <p>There is no publication, so a web challenge travels with the component stacks of its composition and with
     * the profile they declare; when they cannot be determined it is not sent.
     */
    @Override
    public BaselineHandoff start(BaselineRun run) {
        if (run.getTestsCommitSha() == null || run.getTestsCommitSha().isBlank()) {
            return BaselineHandoff.ended(BaselineOutcome.failed(NO_TESTS));
        }
        boolean web = componentStacks.isWebChallenge(run.getChallengeStackId());
        Optional<ComponentStackDispatch.StackPlan> plan = componentStacks.planOf(run.getChallengeStackId(),
                run.getComposition(), run.getChallengeId(), run.getTestsCommitSha());
        if (web && plan.isEmpty()) {
            return BaselineHandoff.ended(BaselineOutcome.failed(STACKS_UNRESOLVED));
        }
        Optional<String> languageProfile = run.getLanguage() == null ? Optional.empty()
                : toolchains.find(run.getLanguage()).map(toolchain -> toolchain.descriptor().sandboxProfileId());
        if (languageProfile.isEmpty()) {
            return BaselineHandoff.ended(BaselineOutcome.failed(NO_TOOLCHAIN));
        }
        // A console challenge whose composition grades a frontend with its own stack travels with that stack too, as
        // its attempts do; without it the frontend would not run and a bug planted there could never be detected.
        Optional<List<ComponentStack>> declared = web ? Optional.empty()
                : componentStacks.declaredStacksOf(run.getComposition(), run.getChallengeId(),
                        run.getTestsCommitSha());
        if (declared.filter(List::isEmpty).isPresent()) {
            return BaselineHandoff.ended(BaselineOutcome.failed(COMPONENT_STACKS_UNRESOLVED));
        }
        String profileId = plan.map(ComponentStackDispatch.StackPlan::profileId).orElseGet(languageProfile::get);
        List<ComponentStack> stacks = plan.map(ComponentStackDispatch.StackPlan::stacks)
                .orElseGet(() -> declared.orElse(List.of()));
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(run.getChallengeStackId(), stacks, profileId)) {
            return BaselineHandoff.ended(BaselineOutcome.failed(STACKS_UNRESOLVED));
        }
        String repository;
        try {
            RepositorySlug slug = RepositorySlug.of(run.getRepositoryUrl());
            repository = slug.owner() + "/" + slug.name();
        } catch (ProviderClientException unparseable) {
            return BaselineHandoff.ended(BaselineOutcome.failed(BAD_REPOSITORY));
        }
        try {
            return BaselineHandoff.inFlight(sandboxExecutionClient.submitExecution(
                    request(run, profileId, repository, stacks)).getExecutionId());
        } catch (SandboxRejectedException rejected) {
            log.warn("The sandbox refused the original-code run {} of challenge {}: {}", run.getBaselineId(),
                    run.getChallengeId(), rejected.getMessage());
            return BaselineHandoff.ended(BaselineOutcome.failed(REJECTED_PREFIX + rejected.getMessage()));
        } catch (SandboxUnavailableException unavailable) {
            log.warn("Sandbox unavailable for the original-code run {} of challenge {}", run.getBaselineId(),
                    run.getChallengeId(), unavailable);
            return BaselineHandoff.ended(BaselineOutcome.failed(UNAVAILABLE));
        }
    }

    /**
     * Builds the Sandbox request of an original-code run: the template commit as the source, the tests commit as
     * the tests, and, for a web challenge, the component stacks that tell the Sandbox which module to run.
     *
     * @param run the run being started
     * @param profileId grading profile to run with, the stack's one for a web challenge
     * @param repository repository that holds both commits
     * @param stacks component stacks of the composition, empty for a console challenge
     * @return the request, with no stacks at all when the list is empty
     */
    private SandboxExecutionRequest request(BaselineRun run, String profileId, String repository,
            List<ComponentStack> stacks) {
        // The sandbox requires a student and a course: the run is the
        // professor's, inside the challenge's course.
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

    /**
     * The Sandbox needs a student and a course; when the run has none the challenge id stands in.
     *
     * @param value the creator or course of the run, possibly null or blank
     * @param run the run that carries the challenge id
     * @return the value, or the challenge id when the value is missing
     */
    private static String orChallenge(String value, BaselineRun run) {
        return value == null || value.isBlank() ? run.getChallengeId() : value;
    }
}
