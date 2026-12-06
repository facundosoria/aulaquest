package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.PreparedTemplateBinding;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Creates the student workspace of one attempt in the background and moves the
 * row from PROVISIONING to READY, or to FAILED when it gives up.
 *
 * <p>The row is the durable intent, written by the fast part of
 * {@code AttemptService#start}. A run first takes a lease on it with a
 * conditional update, so two threads or two instances never provision the same
 * row at once; every step is idempotent — the repository name is deterministic
 * and the provider call is get-or-create, the snapshot verification re-reads
 * immutable commits, and the binding is written once, inside the transaction
 * that flips the row to READY — so a run that died half way is simply done
 * again. No database transaction is held while the provider is called. A
 * transient failure leaves the row PROVISIONING with the lease moved to the
 * next attempt (capped exponential backoff); any other failure, or running out
 * of attempts, makes the row FAILED with a stable error code. {@link #run(String)}
 * never throws: every exception is classified, recorded and logged, and the log
 * carries the logging context the dispatcher propagated.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptProvisioningJob {

    /** Job logger. */
    private static final Logger LOG = LoggerFactory.getLogger(AttemptProvisioningJob.class);

    /** Factor the retry backoff doubles with on every attempt. */
    private static final int BACKOFF_FACTOR = 2;

    /** Largest exponent applied to the backoff, which keeps the shift far from overflowing. */
    private static final int MAX_BACKOFF_EXPONENT = 20;

    /** Attempt repository, source and target of the provisioning state. */
    private final AttemptJpaRepository repository;

    /** Provisioning configuration: lease, attempts and backoff. */
    private final AttemptProvisioningProperties properties;

    /** Per-cohort and per-course Git configuration. */
    private final CourseGitConfigPort courseGitConfigPort;

    /** Applies the challenge-then-global base template precedence. */
    private final BaseTemplateResolver baseTemplateResolver;

    /** Module properties, source of the global base template. */
    private final WorkspaceGitProperties gitProperties;

    /** Creates the student repository and verifies its snapshot. */
    private final WorkspaceService workspaceService;

    /** Writes the attempt and its immutable binding when the workspace is ready. */
    private final AttemptTemplateBindingService templateBindings;

    /** Phase timings of the background provisioning. */
    private final ProvisioningTimings timings;

    /** Outcome meters of the background provisioning. */
    private final AttemptProvisioningMetrics metrics;

    /** Time source of the leases and the backoff. */
    private final Clock clock;

    /** Terminal abort pipeline; optional only in isolated unit tests. */
    private AttemptTechnicalAbortService technicalAborts;

    /**
     * Wires the terminal technical abort pipeline used when the job gives up.
     * @param abortService terminal abort pipeline
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTechnicalAborts(AttemptTechnicalAbortService abortService) {
        this.technicalAborts = abortService;
    }

    /**
     * Reads the readable repository name reserved for an attempt and proves it
     * still matches the trusted challenge slug and student legajo, so a repeated
     * run finds the same repository an interrupted one created.
     * @param attempt the attempt being provisioned
     * @return the immutable reserved repository name
     * @throws WorkspaceNotConfiguredException when a legacy attempt has no readable name
     * @throws RepositoryConflictException when the persisted name diverges from its reservation
     */
    static String attemptRepositoryName(AttemptEntity attempt) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String templateSlug = challenge == null ? null : challenge.getRepositorySlug();
        if (templateSlug == null || templateSlug.isBlank() || attempt.getRepositoryName() == null
                || attempt.getAttemptOrdinal() == null) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt has no readable repository name; legacy attempts are evidence only");
        }
        AttemptRepositoryName expected;
        try {
            expected = AttemptRepositoryName.of(templateSlug, attempt.getStudentLegajo(),
                    attempt.getAttemptOrdinal());
        } catch (RuntimeException invalid) {
            throw new RepositoryConflictException("The attempt repository reservation is inconsistent", invalid);
        }
        if (!expected.name().equalsIgnoreCase(attempt.getRepositoryName())) {
            throw new RepositoryConflictException("The attempt repository reservation is inconsistent");
        }
        return expected.name();
    }

    /**
     * Provisions an attempt if nobody else is doing it. Every failure is handled
     * here: the callers are an executor thread and the sweeper, neither of which
     * should see an exception.
     * @param attemptId the attempt to provision
     */
    public void run(String attemptId) {
        try {
            claimAndProvision(attemptId);
        } catch (RuntimeException unexpected) {
            LOG.error("The provisioning job of attempt {} failed unexpectedly; the sweeper will pick it up",
                    attemptId, unexpected);
        }
    }

    private void claimAndProvision(String attemptId) {
        Instant now = clock.instant();
        String claimToken = UUID.randomUUID().toString();
        if (repository.claimForProvisioning(attemptId, ProvisioningStatus.PROVISIONING, now,
                now.plus(properties.getLease()), claimToken, Math.max(1, properties.getMaxAttempts())) == 0) {
            LOG.debug("Attempt {} is not claimable (done, failed, leased or unknown)", attemptId);
            return;
        }
        AttemptEntity attempt = repository.findByIdWithEvaluationContext(attemptId).orElse(null);
        if (attempt == null) {
            LOG.warn("Attempt {} disappeared after it was claimed", attemptId);
            return;
        }
        long startedAt = clock.millis();
        try {
            if (!provision(attempt, claimToken)) {
                return;
            }
            long elapsedMillis = clock.millis() - startedAt;
            metrics.ready(elapsedMillis);
            LOG.info("Attempt {} is READY after {} attempt(s), {} ms since it was claimed", attemptId,
                    attempt.getProvisioningAttempts(), elapsedMillis);
        } catch (PreparationExpiredException expired) {
            handleTerminalFailure(attempt, claimToken, expired, AttemptTechnicalAbortService.PREPARATION_TIMEOUT);
        } catch (RuntimeException failure) {
            handleTerminalFailure(attempt, claimToken, failure,
                    AttemptTechnicalAbortService.PROVIDER_TERMINAL_FAILURE);
        }
    }

    private void handleTerminalFailure(AttemptEntity attempt, String claimToken, RuntimeException failure,
            String technicalReason) {
        if (recordFailure(attempt, claimToken, failure) && technicalAborts != null
                && attempt.requiresActivation()) {
            technicalAborts.abortExpired(attempt.getId(), technicalReason, "background-provisioning-terminal");
        }
    }

    /**
     * Runs the provisioning steps, renewing the token-fenced lease before every
     * one. A renewal that matches no row means the row was finished or taken over
     * by another run, so this run stops quietly instead of fighting it: the
     * fenced writes below would refuse anyway, and the row is no longer ours.
     * @param attempt the claimed attempt
     * @param claimToken the token of this run
     * @return whether this run still owned the row and completed the binding
     */
    private boolean provision(AttemptEntity attempt, String claimToken) {
        if (!renew(attempt.getId(), claimToken)) {
            return false;
        }
        requirePreparationTime(attempt);
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        // A published challenge builds the attempt from the revision the Motor named, not from what the professor
        // may be editing now; only the current template has to be certified at this point.
        AttemptTemplateBindingService.AttemptTemplateSource source =
                templateBindings.sourceFor(challenge, attempt.getRequestedPublicationId());
        boolean fromRevision = source.fromRevision(challenge);
        if (!fromRevision) {
            templateBindings.ensureCertified(challenge);
            AttemptTemplateBindingService.requireCertifiedSanitizedTemplate(challenge);
        }
        String templateCommit = fromRevision ? source.mainSha() : challenge.getSanitizedTemplateCommitSha();
        GitCourseConfig destinationConfig = resolveDestinationConfig(attempt);
        OrganizationGitRepositoryConfig templateSource =
                workspaceService.resolveTemplateSource(challenge.getOrganizationId());
        ResolvedBaseTemplate baseTemplate = baseTemplateResolver.resolve(challenge.getRepositoryUrl(),
                templateCommit, gitProperties.getGithub().getBaseTemplateRepository(),
                gitProperties.getGithub().getBaseTemplateCommitSha(), AttemptStackLanguage.of(attempt),
                frontendKindOf(challenge));
        PreparedTemplateBinding prepared = templateBindings.prepare(challenge, baseTemplate, source);
        CreateWorkspaceCommand command = new CreateWorkspaceCommand(baseTemplate.repositoryUrl(),
                attemptRepositoryName(attempt), WorkspaceService.MAIN_BRANCH, attempt.getStudentId(),
                AccessLevel.NONE, challenge.getCourseId(), "practical-attempt:" + attempt.getId());
        WorkspaceRepository workspace = timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, "background_provision",
                command.repositoryName(), () -> workspaceService.provision(destinationConfig,
                        templateSource, baseTemplate.commitSha(), command));
        // Persist the exact generated head before any verification/binding: if the attempt is aborted
        // while this run continues, the cleanup uses this checkpoint instead of forgeable commit text.
        repository.recordGeneratedRepository(attempt.getId(), workspace.id(), workspace.headCommitSha(),
                clock.instant());
        if (!renew(attempt.getId(), claimToken)) {
            return false;
        }
        VerifiedTemplateSnapshot verified = timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START,
                "background_verify_template", command.repositoryName(), () -> workspaceService
                        .verifyTemplateSnapshot(destinationConfig, templateSource, command, workspace,
                                baseTemplate.commitSha()));
        if (!renew(attempt.getId(), claimToken)) {
            return false;
        }
        timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, "background_bind_workspace", attempt.getId(),
                () -> templateBindings.completeProvisioning(attempt.getId(), prepared, verified, workspace,
                        claimToken));
        return true;
    }

    private static FrontendKind frontendKindOf(PracticalChallengeEntity challenge) {
        return challenge.getChallengeType() == null || challenge.getChallengeType().getFrontendKind() == null
                ? FrontendKind.NONE : challenge.getChallengeType().getFrontendKind();
    }

    private void requirePreparationTime(AttemptEntity attempt) {
        if (attempt.requiresActivation()
                && clock.instant().isAfter(attempt.getCreationDatetime().plus(properties.getMaxPreparation()))) {
            throw new PreparationExpiredException();
        }
    }

    /**
     * Renews the lease of this run while it still owns the row.
     * @param attemptId the attempt id
     * @param claimToken the token of this run
     * @return whether the row still belongs to this run
     */
    private boolean renew(String attemptId, String claimToken) {
        Instant now = clock.instant();
        boolean renewed = repository.renewClaim(attemptId, ProvisioningStatus.PROVISIONING, claimToken,
                now.plus(properties.getLease())) == 1;
        if (!renewed) {
            LOG.info("Attempt {} is no longer owned by this run; leaving it to its current owner", attemptId);
        }
        return renewed;
    }

    /**
     * Resolves the destination Git configuration from the attempt cohort only.
     * The cohort is mandatory and there is no challenge, course or properties
     * fallback, so an attempt can never be written to another organization.
     * @param attempt the attempt being provisioned
     * @return the authorized cohort configuration
     * @throws WorkspaceNotConfiguredException when the attempt cohort has no Git integration
     */
    private GitCourseConfig resolveDestinationConfig(AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt has no authorized course cohort for its Git workspace");
        }
        return courseGitConfigPort.findByCohortId(cohortId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of attempt cohort " + cohortId + " is not configured"));
    }

    private boolean recordFailure(AttemptEntity attempt, String claimToken, RuntimeException failure) {
        ProvisioningFailure classified = ProvisioningFailure.of(failure);
        String fields = classified.fields().isEmpty() ? null : String.join(",", classified.fields());
        Instant now = clock.instant();
        int attempts = attempt.getProvisioningAttempts();
        boolean giveUp = !classified.retryable() || attempts >= Math.max(1, properties.getMaxAttempts());
        if (giveUp) {
            int marked = repository.markFailed(attempt.getId(), ProvisioningStatus.PROVISIONING,
                    ProvisioningStatus.FAILED, claimToken, classified.code().code(), fields, now);
            if (marked == 0) {
                LOG.info("Attempt {} is no longer owned by this run; its failure is not recorded",
                        attempt.getId());
                return false;
            }
            metrics.failed(classified.code().code());
            LOG.error("Attempt {} provisioning FAILED with {} after {} attempt(s)", attempt.getId(),
                    classified.code().code(), attempts, failure);
            return true;
        }
        Duration wait = backoff(attempts, classified.retryAfterSeconds());
        int rescheduled = repository.releaseForRetry(attempt.getId(), ProvisioningStatus.PROVISIONING, claimToken,
                classified.code().code(), fields, now.plus(wait), now);
        if (rescheduled == 0) {
            LOG.info("Attempt {} is no longer owned by this run; its retry is not scheduled", attempt.getId());
            return false;
        }
        LOG.warn("Attempt {} provisioning attempt {}/{} failed with {}, trying again in {} ms: {}",
                attempt.getId(), attempts, properties.getMaxAttempts(), classified.code().code(),
                wait.toMillis(), failure.getMessage());
        return false;
    }

    /** The preparation exceeded its technical limit before the row became READY. */
    public static class PreparationExpiredException extends RuntimeException {

        /** Serial version identifier for the exception serialization. */
        private static final long serialVersionUID = 1L;

        /** Creates the limit signal. */
        public PreparationExpiredException() {
            super("The repository preparation exceeded its technical limit");
        }
    }

    /**
     * Computes the wait before the next attempt: the initial backoff doubled for
     * every attempt already made, capped, and never shorter than what the
     * provider asked for (a rate limit hint).
     * @param attempts the attempts already made, at least one
     * @param providerHintSeconds the retry-after hint of the provider, 0 when none
     * @return the wait until the next attempt may start
     */
    Duration backoff(int attempts, long providerHintSeconds) {
        int exponent = Math.min(Math.max(0, attempts - 1), MAX_BACKOFF_EXPONENT);
        long grown = properties.getInitialBackoff().toMillis() * (long) Math.pow(BACKOFF_FACTOR, exponent);
        long capped = Math.min(properties.getMaxBackoff().toMillis(), Math.max(grown, 0L));
        return Duration.ofMillis(Math.max(capped, Duration.ofSeconds(providerHintSeconds).toMillis()));
    }
}
