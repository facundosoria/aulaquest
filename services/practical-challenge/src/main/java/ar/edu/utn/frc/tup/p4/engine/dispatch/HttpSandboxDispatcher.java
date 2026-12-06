package ar.edu.utn.frc.tup.p4.engine.dispatch;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Asynchronous dispatch: asks the sandbox to execute the attempt by reference.
 * The sandbox clones the student's repository and the pinned tests itself,
 * so no file content travels in the request.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class HttpSandboxDispatcher implements SandboxDispatcher {

    /**
     * Logger of this dispatcher.
     */
    private static final Logger LOG = LoggerFactory.getLogger(HttpSandboxDispatcher.class);

    /**
     * Attempt repository, used to resolve the references of the attempt.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Client of the external sandbox execution service.
     */
    private final SandboxExecutionClient sandboxExecutionClient;

    /**
     * Configuration of the sandbox calls, with the path of the tests.
     */
    private final SandboxClientProperties sandboxClientProperties;

    /**
     * Toolchains of the supported languages, which name the runtime profile
     * the sandbox is asked for.
     */
    private final ToolchainRegistry toolchains;

    /** Keeps retries on the same Sandbox idempotency payload. */
    private final SandboxDispatchPins dispatchPins;

    /**
     * Frozen publication an attempt is pinned to, which fixes the tests it is graded with.
     */
    private final PublishedCompositionPort publishedCompositions;

    /**
     * Says which component stacks of the frozen composition travel with the request.
     */
    private final ComponentStackDispatch componentStacks;

    /**
     * Creates a dispatcher that never sends component stacks.
     * @param attempts attempt repository
     * @param client sandbox execution client
     * @param clientProperties sandbox call configuration
     * @param toolchainRegistry supported toolchains
     * @param pins pins of the first dispatch
     * @param published frozen composition of an attempt
     */
    public HttpSandboxDispatcher(AttemptJpaRepository attempts, SandboxExecutionClient client,
            SandboxClientProperties clientProperties, ToolchainRegistry toolchainRegistry, SandboxDispatchPins pins,
            PublishedCompositionPort published) {
        this(attempts, client, clientProperties, toolchainRegistry, pins, published,
                ComponentStackDispatch.disabled());
    }

    /**
     * Creates the dispatcher.
     * @param attempts attempt repository
     * @param client sandbox execution client
     * @param clientProperties sandbox call configuration
     * @param toolchainRegistry supported toolchains
     * @param pins pins of the first dispatch
     * @param published frozen composition of an attempt
     * @param stacks decides which component stacks are sent
     */
    @Autowired
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public HttpSandboxDispatcher(AttemptJpaRepository attempts, SandboxExecutionClient client,
            SandboxClientProperties clientProperties, ToolchainRegistry toolchainRegistry, SandboxDispatchPins pins,
            PublishedCompositionPort published, ComponentStackDispatch stacks) {
        this.attemptRepository = attempts;
        this.sandboxExecutionClient = client;
        this.sandboxClientProperties = clientProperties;
        this.toolchains = toolchainRegistry;
        this.dispatchPins = pins;
        this.publishedCompositions = published;
        this.componentStacks = stacks;
    }

    /**
     * {@inheritDoc}
     * The files are not carried: the sandbox reads them from git.
     */
    @Override
    public DispatchOutcome dispatch(String correlationKey, List<SourceFile> files, List<FileContent> testFiles,
            EvaluationProfile profile) {
        return dispatch(correlationKey, files, testFiles, profile, null);
    }

    /** {@inheritDoc} */
    @Override
    public DispatchOutcome dispatch(String correlationKey, List<SourceFile> files, List<FileContent> testFiles,
            EvaluationProfile profile, String testsCommitSha) {
        // No transaction here: the lazy challenge must come with the attempt.
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(correlationKey)
                .orElseThrow(() -> new IllegalStateException("Attempt not found: " + correlationKey));

        Optional<PublishedComposition> published = publishedCompositions.publishedCompositionOf(attempt);
        List<ComponentStack> stacks = componentStacks.stacksOf(published, attempt.getPracticalChallenge().getId(),
                frozenTestsShaOf(testsCommitSha, published, attempt.getPracticalChallenge()));
        String profileId = componentStacks.profileOf(published, profile.getLanguage())
                .orElseGet(() -> sandboxProfileId(profile));
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(attempt.getPracticalChallenge().getStackId(), stacks,
                profileId)) {
            // Never run a web service challenge as a console: it never starts and would publish a false zero.
            // No retry can change the deployment flags or the publication, so the correction is closed at once
            // instead of burning the retries of the sweeper, and a teacher can requeue it once the chain is on.
            throw new WebStackNotDispatchableException("Attempt " + correlationKey + " belongs to a challenge with "
                    + "the web stack " + attempt.getPracticalChallenge().getStackId() + " but the run would ask for "
                    + "the profile " + profileId + " instead of the one the stack declares");
        }
        SandboxExecutionRequest current = buildRequest(correlationKey, attempt, profileId, testsCommitSha, published);
        SandboxExecutionRequest request = withStacks(dispatchPins.pinned(current), current, stacks, published,
                attempt.getPracticalChallenge().getId());
        refuseAPinThatRunsAsAConsole(correlationKey, attempt.getPracticalChallenge().getStackId(), request);

        try {
            return DispatchOutcome.pending(sandboxExecutionClient.submitExecution(request).getExecutionId());
        } catch (SandboxRejectedException rejected) {
            LOG.warn("The sandbox rejected the execution of attempt {} (not retryable): {}",
                    correlationKey, rejected.getMessage());
            throw rejected;
        } catch (SandboxUnavailableException ex) {
            LOG.warn("Sandbox unavailable dispatching attempt {}, evaluation stays partial", correlationKey, ex);
        }
        return DispatchOutcome.pending();
    }

    /** {@inheritDoc}
     */
    @Override
    public boolean isAsynchronous() {
        return true;
    }

    /**
     * Adds the component stacks of the frozen composition to the pinned request. They are derived from the
     * immutable publication at every dispatch, so a retry repeats them without storing anything; they are added
     * only when the pinned request still names the publication they come from and asks for the profile they need.
     * A pin taken before the stacks could travel holds another profile: the Sandbox refuses a profile that contradicts
     * the grading file, so that pin is repeated as it was, which is also what the Sandbox may already have seen.
     * @param pinned the request with the pinned content
     * @param current the request built from the current state, which names the publication read now
     * @param currentStacks the component stacks of that composition for the tests commit of {@code current}
     * @param published the frozen composition the stacks come from; the stacks are decided again when the pin holds
     *        another tests commit, because the declared components belong to the commit they were read from
     * @param challengeId the challenge whose tests repository holds the commit
     * @return the pinned request, with the stacks when there are any to send
     */
    private SandboxExecutionRequest withStacks(SandboxExecutionRequest pinned, SandboxExecutionRequest current,
            List<ComponentStack> currentStacks, Optional<PublishedComposition> published, String challengeId) {
        List<ComponentStack> stacks = Objects.equals(pinned.getTestsSha(), current.getTestsSha()) ? currentStacks
                : componentStacks.stacksOf(published, challengeId, pinned.getTestsSha());
        if (stacks.isEmpty() || !Objects.equals(pinned.getPublicationId(), current.getPublicationId())
                || !Objects.equals(pinned.getPublicationRevision(), current.getPublicationRevision())
                || !Objects.equals(pinned.getProfileId(), current.getProfileId())) {
            return pinned;
        }
        return SandboxExecutionRequest.builder()
                .attemptId(pinned.getAttemptId()).profileId(pinned.getProfileId())
                .studentId(pinned.getStudentId()).courseId(pinned.getCourseId())
                .sourceRepo(pinned.getSourceRepo()).sourceSha(pinned.getSourceSha())
                .testsRepo(pinned.getTestsRepo()).testsSha(pinned.getTestsSha()).testsPath(pinned.getTestsPath())
                .idempotencyKey(pinned.getIdempotencyKey())
                .publicationId(pinned.getPublicationId()).publicationRevision(pinned.getPublicationRevision())
                .componentStacks(stacks).build();
    }

    /**
     * Judges the request that will really leave. The check before the pin judges the current state, which a pin can
     * override: a web challenge whose pin cannot carry its stacks would run as a console and publish a false zero, so
     * it is refused like any other web challenge whose stacks cannot travel.
     * @param correlationKey the attempt id, for the message
     * @param challengeStackId the {@code stack_id} of the challenge
     * @param request the request with the pinned content and its stacks
     */
    private void refuseAPinThatRunsAsAConsole(String correlationKey, String challengeStackId,
            SandboxExecutionRequest request) {
        List<ComponentStack> sent = request.getComponentStacks() == null ? List.of() : request.getComponentStacks();
        if (componentStacks.wouldGradeAWebChallengeAsAConsole(challengeStackId, sent, request.getProfileId())) {
            throw new WebStackNotDispatchableException("Attempt " + correlationKey + " belongs to a challenge with "
                    + "the web stack " + challengeStackId + " but its pinned dispatch asks for the profile "
                    + request.getProfileId() + " and cannot carry the component stacks");
        }
    }

    /**
     * The tests commit the run is built with. An explicit pin of the correction wins; otherwise a published attempt
     * is graded with the tests its publication froze, never with the mutable draft commit the challenge holds now.
     * @param testsCommitSha the explicit pin of the correction, may be null
     * @param published the frozen composition of the attempt, if any
     * @param challenge the challenge of the attempt
     * @return the commit, which may be null when nothing records one
     */
    private static String frozenTestsShaOf(String testsCommitSha, Optional<PublishedComposition> published,
            PracticalChallengeEntity challenge) {
        return testsCommitSha != null ? testsCommitSha
                : published.map(PublishedComposition::testsSha).orElse(challenge.getTestsVersionCommitSha());
    }

    /**
     * Builds a request only when its repository and commit references are valid.
     * @param correlationKey the attempt id
     * @param attempt the attempt, with its challenge loaded
     * @param profileId the runtime profile the sandbox is asked for
     * @param testsCommitSha immutable test commit captured by the correction
     * @param published the frozen composition of the attempt, if any
     * @return the request to dispatch */
    private SandboxExecutionRequest buildRequest(String correlationKey, AttemptEntity attempt,
            String profileId, String testsCommitSha, Optional<PublishedComposition> published) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String frozenTestsSha = frozenTestsShaOf(testsCommitSha, published, challenge);
        return SandboxExecutionRequest.builder()
                .attemptId(correlationKey)
                .profileId(profileId)
                .studentId(attempt.getStudentId())
                .courseId(cohortOf(correlationKey, attempt))
                .sourceRepo(repoOf(correlationKey, "student", attempt.getRepositoryUrl()))
                .sourceSha(shaOf(correlationKey, "delivered", attempt.getSubmittedSha()))
                .testsRepo(repoOf(correlationKey, "tests", challenge.getRepositoryUrl()))
                .testsSha(shaOf(correlationKey, "pinned tests", frozenTestsSha))
                .testsPath(sandboxClientProperties.getTestsPath())
                .idempotencyKey(correlationKey)
                .publicationId(published.map(frozen -> frozen.publicationId().toString()).orElse(null))
                .publicationRevision(published.map(PublishedComposition::publicationRevision).orElse(null))
                .build();
    }

    /**
     * Runtime profile the sandbox is asked to run, as declared by the
     * toolchain of the language being evaluated.
     * @param profile the applied rubric
     * @return the sandbox runtime profile id
     * @throws InvalidEvaluationRequestException if no toolchain serves it
     */
    private String sandboxProfileId(EvaluationProfile profile) {
        return toolchains.find(profile.getLanguage())
                .map(toolchain -> toolchain.descriptor().sandboxProfileId())
                .orElseThrow(() -> new InvalidEvaluationRequestException(
                        "No toolchain supports the language: " + profile.getLanguage()));
    }

    /**
     * Uses the attempt cohort as the Git-flow identity. There is no fallback to
     * the challenge or course: an attempt without an authorized cohort cannot be
     * dispatched.
     * @param correlationKey the attempt id, for the message
     * @param attempt the attempt, with its challenge loaded
     * @return the authorized attempt cohort id
     */
    private static String cohortOf(String correlationKey, AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            throw new InvalidEvaluationRequestException("The Git cohort of attempt "
                    + correlationKey + " is not recorded");
        }
        return cohortId;
    }

    /**
     * Resolves a repository reference to {@code owner/name}.
     * @param correlationKey the attempt id, for the message
     * @param role which repository it is, for the message
     * @param repositoryUrl the stored reference
     * @return the {@code owner/name} of the repository
     */
    private static String repoOf(String correlationKey, String role, String repositoryUrl) {
        try {
            RepositorySlug slug = RepositorySlug.of(repositoryUrl);
            return slug.owner() + "/" + slug.name();
        } catch (ProviderClientException unparseable) {
            throw new InvalidEvaluationRequestException("The " + role + " repository of attempt "
                    + correlationKey + " is missing or is not a valid reference", unparseable);
        }
    }

    /**
     * Checks that a commit reference is present before it is dispatched.
     * @param correlationKey the attempt id, for the message
     * @param role which commit it is, for the message
     * @param sha the stored commit
     * @return the same sha
     */
    private static String shaOf(String correlationKey, String role, String sha) {
        if (sha == null || sha.isBlank()) {
            throw new InvalidEvaluationRequestException("The " + role + " commit of attempt "
                    + correlationKey + " is not recorded");
        }
        return sha;
    }
}
