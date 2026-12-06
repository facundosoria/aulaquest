package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRequest;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeRunner;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeSnapshot;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Phase-2 regrade runner: commits the copy to the platform repository and dispatches that commit to the
 * sandbox. The request mirrors the one of an attempt, but its source is the platform snapshot and its
 * identifiers belong to the re-correction ({@code regrade:<id>}), so it never reads or writes the
 * attempt. The result comes back through the sandbox result listener, which hands it to
 * {@code RegradeResultHandler}.
 *
 * <p>If the commit fails nothing is dispatched; if the sandbox is down or refuses the run, the copy ends
 * in ERROR with the reason, and the snapshot it did commit is kept in the row.
 *
 * <p>The copy takes the stack decision of a first grade: the {@code component_stacks} and profile of the frozen
 * publication of the attempt travel, whatever the challenge declares, because the Sandbox only grades a service when
 * the dispatch declares its stack. When a challenge with a web stack cannot send them the copy ends in ERROR with
 * {@link #WEB_STACK_NOT_DISPATCHABLE} before anything is committed, instead of running the service as a console.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class SandboxRegradeRunner implements RegradeRunner {

    /** Prefix of the identifiers of a re-correction run, in the sandbox and as idempotency key. */
    static final String CORRELATION_PREFIX = "regrade:";

    /** Reason of an ERROR when the challenge declares a web stack and its component stacks cannot travel. */
    static final String WEB_STACK_NOT_DISPATCHABLE = "WEB_STACK_NOT_DISPATCHABLE";

    /** Commits the copy and gives back the snapshot the sandbox runs. */
    private final RegradeSnapshotStore snapshots;

    /** Persistence of the re-correction, to register the snapshot before the handoff. */
    private final AttemptRegradeRepository regrades;

    /** Sandbox that receives the executions. */
    private final SandboxExecutionClient sandboxClient;

    /** Sandbox client settings, such as the tests path. */
    private final SandboxClientProperties clientProperties;

    /** Toolchains, which give the sandbox profile of each language. */
    private final ToolchainRegistry toolchains;

    /** Decides the profile a web stack challenge is graded with. */
    private final ComponentStackDispatch componentStacks;

    /** Frozen composition of the attempt, which says which component stacks travel. */
    private final PublishedCompositionPort publishedCompositions;

    /**
     * Creates the runner.
     * @param regradeSnapshots commits the copy to the platform repository
     * @param regradeRepository persistence of the re-correction
     * @param sandbox the sandbox execution client
     * @param properties the sandbox client settings
     * @param toolchainRegistry the toolchains
     * @param stacks decides the profile of a web stack challenge
     * @param published reads the frozen composition of the attempt
     */
    public SandboxRegradeRunner(RegradeSnapshotStore regradeSnapshots, AttemptRegradeRepository regradeRepository,
            SandboxExecutionClient sandbox, SandboxClientProperties properties,
            ToolchainRegistry toolchainRegistry, ComponentStackDispatch stacks, PublishedCompositionPort published) {
        this.snapshots = regradeSnapshots;
        this.regrades = regradeRepository;
        this.sandboxClient = sandbox;
        this.clientProperties = properties;
        this.toolchains = toolchainRegistry;
        this.componentStacks = stacks;
        this.publishedCompositions = published;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public RegradeOutcome run(RegradeRequest request) {
        String cohortId = cohortOf(request.attempt());
        StackDecision stacks = stackDecisionOf(request);
        if (stacks == null) {
            return RegradeOutcome.failed(WEB_STACK_NOT_DISPATCHABLE, null);
        }
        RegradeSnapshot snapshot;
        try {
            snapshot = snapshots.publish(request.attempt(), request.regradeId(), request.files());
        } catch (RuntimeException commitFailed) {
            log.warn("The snapshot of re-correction {} could not be committed; nothing was dispatched",
                    request.regradeId(), commitFailed);
            return RegradeOutcome.failed(AttemptRegrade.SNAPSHOT_FAILED, null);
        }
        if (!isComplete(snapshot) || !regrades.recordSnapshot(request.regradeId(), snapshot)) {
            log.warn("The snapshot of re-correction {} could not be registered before the handoff; "
                    + "nothing was dispatched", request.regradeId());
            return RegradeOutcome.failed(AttemptRegrade.SNAPSHOT_FAILED, snapshot);
        }
        SandboxExecutionRequest sandboxRequest = buildRequest(request, snapshot, cohortId, stacks);
        try {
            SandboxExecutionResult execution = sandboxClient.submitExecution(sandboxRequest);
            return RegradeOutcome.pending(execution.getExecutionId(), snapshot);
        } catch (SandboxRejectedException rejected) {
            log.warn("The sandbox rejected re-correction {}: {}", request.regradeId(), rejected.getMessage());
            return RegradeOutcome.failed(AttemptRegrade.SANDBOX_REJECTED, snapshot);
        } catch (SandboxUnavailableException unavailable) {
            log.warn("The sandbox is unavailable for re-correction {}", request.regradeId(), unavailable);
            return RegradeOutcome.failed(AttemptRegrade.SANDBOX_UNAVAILABLE, snapshot);
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean requiresLocalTestFiles() {
        return false;
    }

    /**
     * The stacks and profile of the copy, decided as in a first grade of the same attempt: only the frozen
     * publication says which stacks travel, not the {@code stack_id} of the challenge. A publication without stacks
     * keeps the language profile and sends no stacks, as before. The publication is kept either way, because the copy
     * runs with its frozen tests.
     * @param request the re-correction
     * @return the decision, or null when the challenge declares a web stack that would run as a console
     */
    private StackDecision stackDecisionOf(RegradeRequest request) {
        AttemptEntity attempt = request.attempt();
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        Optional<PublishedComposition> published = publishedCompositions.publishedCompositionOf(attempt);
        // A bug-fix or refactoring regrade pins its own tests commit; the declared components are those of the
        // evaluation at the commit that is sent.
        List<ComponentStack> stacks = componentStacks.stacksOf(published, challenge.getId(),
                testsSha(request, challenge, published));
        String profileId = componentStacks.profileOf(published, request.profile().getLanguage())
                .orElseGet(() -> sandboxProfileId(request));
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(challenge.getStackId(), stacks, profileId)) {
            log.warn("Re-correction {} of attempt {} is not dispatched: the challenge {} declares the web stack {} "
                    + "and its component stacks cannot travel", request.regradeId(), attempt.getId(),
                    challenge.getId(), challenge.getStackId());
            return null;
        }
        return new StackDecision(profileId, stacks, stacks.isEmpty() ? Optional.empty() : published, published);
    }

    private SandboxExecutionRequest buildRequest(RegradeRequest request, RegradeSnapshot snapshot, String cohortId,
            StackDecision stacks) {
        AttemptEntity attempt = request.attempt();
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String runId = CORRELATION_PREFIX + request.regradeId();
        return SandboxExecutionRequest.builder()
                .attemptId(runId)
                .profileId(stacks.profileId())
                .studentId(attempt.getStudentId())
                .courseId(cohortId)
                .sourceRepo(snapshot.repository())
                .sourceSha(snapshot.sha())
                .testsRepo(slugOf(challenge.getRepositoryUrl()))
                .testsSha(testsSha(request, challenge, stacks.frozen()))
                .testsPath(clientProperties.getTestsPath())
                .idempotencyKey(runId)
                .publicationId(stacks.published().map(frozen -> frozen.publicationId().toString()).orElse(null))
                .publicationRevision(stacks.published().map(PublishedComposition::publicationRevision).orElse(null))
                .componentStacks(stacks.stacks().isEmpty() ? null : stacks.stacks())
                .build();
    }

    private static boolean isComplete(RegradeSnapshot snapshot) {
        return snapshot != null && snapshot.repository() != null && !snapshot.repository().isBlank()
                && snapshot.sha() != null && !snapshot.sha().isBlank();
    }

    private static String cohortOf(AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            throw new InvalidEvaluationRequestException(
                    "The Git cohort of attempt " + attempt.getId() + " is not recorded");
        }
        return cohortId;
    }

    private static String testsSha(RegradeRequest request, PracticalChallengeEntity challenge,
            Optional<PublishedComposition> frozen) {
        if (request.retestTestsSha() != null) {
            return request.retestTestsSha();
        }
        if (request.bugFixReferences() != null) {
            return request.bugFixReferences().testsSha();
        }
        if (request.refactoringReferences() != null) {
            return request.refactoringReferences().testsSha();
        }
        return frozen.map(PublishedComposition::testsSha).orElse(challenge.getTestsVersionCommitSha());
    }

    private String sandboxProfileId(RegradeRequest request) {
        return toolchains.find(request.profile().getLanguage())
                .map(toolchain -> toolchain.descriptor().sandboxProfileId())
                .orElseThrow(() -> new InvalidEvaluationRequestException(
                        "No toolchain supports the language: " + request.profile().getLanguage()));
    }

    private static String slugOf(String repositoryUrl) {
        RepositorySlug slug = RepositorySlug.of(repositoryUrl);
        return slug.owner() + "/" + slug.name();
    }

    /**
     * The profile and component stacks a copy is dispatched with.
     * @param profileId the Sandbox profile
     * @param stacks the component stacks that travel, empty when none
     * @param published the frozen composition, present only when its stacks travel
     * @param frozen the publication of the attempt, present whether or not its stacks travel
     */
    private record StackDecision(String profileId, List<ComponentStack> stacks,
            Optional<PublishedComposition> published, Optional<PublishedComposition> frozen) {
    }
}
