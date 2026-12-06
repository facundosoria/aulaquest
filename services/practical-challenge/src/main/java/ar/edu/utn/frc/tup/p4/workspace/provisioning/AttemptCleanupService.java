package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable, safe cleanup of an attempt-owned student repository. Every run takes a
 * token-fenced lease, re-proves the ownership and the absence of student work
 * through the provider port and then confirms, preserves or reschedules the row.
 * A missing configuration or a provider failure leaves the cleanup pending; a
 * repository with student work or unproven ownership is preserved forever and is
 * never deleted by a later run.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptCleanupService {

    /** Largest exponent applied to the cleanup backoff. */
    private static final int MAX_BACKOFF_EXPONENT = 20;

    /** Outcome of one cleanup run. */
    public enum Outcome {

        /** The repository is absent or was deleted. */
        CONFIRMED,

        /** The repository was preserved because the delete could not be proven safe. */
        PRESERVED,

        /** The cleanup could not run now and is retried later. */
        RETRY,

        /** The row was not claimable (already done, leased elsewhere or unknown). */
        NOT_ATTEMPTED
    }

    /** Attempts. */
    private final AttemptJpaRepository attempts;

    /** Immutable bindings, source of the bound workspace head. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** Per-cohort Git configuration. */
    private final CourseGitConfigPort courseGitConfigPort;

    /** Git provider implementations. */
    private final GitProviderFactory providerFactory;

    /** Configuration of the lease and the backoff. */
    private final AttemptProvisioningProperties properties;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param bindingRepository immutable bindings
     * @param gitConfigPort per-cohort Git configuration
     * @param gitProviderFactory Git provider implementations
     * @param provisioningProperties cleanup configuration
     * @param timeSource time source
     */
    public AttemptCleanupService(AttemptJpaRepository attemptRepository,
            AttemptTemplateBindingJpaRepository bindingRepository, CourseGitConfigPort gitConfigPort,
            GitProviderFactory gitProviderFactory, AttemptProvisioningProperties provisioningProperties,
            Clock timeSource) {
        this.attempts = attemptRepository;
        this.bindings = bindingRepository;
        this.courseGitConfigPort = gitConfigPort;
        this.providerFactory = gitProviderFactory;
        this.properties = provisioningProperties;
        this.clock = timeSource;
    }

    /**
     * Processes one cleanup row if it is due and nobody else holds it.
     * @param attemptId the attempt whose repository is cleaned
     * @return the outcome of this run
     */
    public Outcome cleanup(String attemptId) {
        Instant now = clock.instant();
        String token = UUID.randomUUID().toString();
        if (attempts.claimCleanup(attemptId, AttemptEntity.CLEANUP_PENDING, now,
                now.plus(properties.getCleanupLease()), token) == 0) {
            return Outcome.NOT_ATTEMPTED;
        }
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId).orElse(null);
        if (attempt == null) {
            attempts.confirmCleanup(attemptId, token, AttemptEntity.CLEANUP_CONFIRMED);
            return Outcome.CONFIRMED;
        }
        try {
            return run(attempt, token, now);
        } catch (RuntimeException failure) {
            reschedule(attempt, token, now, failure);
            return Outcome.RETRY;
        }
    }

    private Outcome run(AttemptEntity attempt, String token, Instant now) {
        Optional<GitCourseConfig> config = cohortConfig(attempt);
        if (config.isEmpty()) {
            log.warn("Cleanup of attempt {} waits for its cohort Git configuration", attempt.getId());
            reschedule(attempt, token, now, null);
            return Outcome.RETRY;
        }
        String repositoryName = attempt.getRepositoryName();
        if (repositoryName == null || repositoryName.isBlank()) {
            if (attempt.getRepositoryUrl() == null) {
                attempts.confirmCleanup(attempt.getId(), token, AttemptEntity.CLEANUP_CONFIRMED);
                return Outcome.CONFIRMED;
            }
            attempts.preserveCleanup(attempt.getId(), token, AttemptEntity.CLEANUP_PRESERVED,
                    StudentRepositoryCleanupResult.OWNERSHIP_UNPROVEN);
            return Outcome.PRESERVED;
        }
        String marker = "practical-attempt:" + attempt.getId();
        String expectedHead = bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getWorkspaceCommitSha)
                .orElse(attempt.getRepositoryGeneratedHead());
        GitProviderPort provider = providerFactory.getProvider(config.get().providerType());
        StudentRepositoryCleanupResult result = provider.deleteOwnedStudentRepository(config.get(), repositoryName,
                marker, attempt.getRepositoryProviderId(), expectedHead);
        if (result.status() == StudentRepositoryCleanupResult.Status.PRESERVED) {
            attempts.preserveCleanup(attempt.getId(), token, AttemptEntity.CLEANUP_PRESERVED, result.reason());
            log.warn("Cleanup of attempt {} preserved repository {}: {}", attempt.getId(), repositoryName,
                    result.reason());
            return Outcome.PRESERVED;
        }
        attempts.confirmCleanup(attempt.getId(), token, AttemptEntity.CLEANUP_CONFIRMED);
        log.info("Cleanup of attempt {} confirmed for repository {}", attempt.getId(), repositoryName);
        return Outcome.CONFIRMED;
    }

    private Optional<GitCourseConfig> cohortConfig(AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            return Optional.empty();
        }
        return courseGitConfigPort.findByCohortId(cohortId);
    }

    private void reschedule(AttemptEntity attempt, String token, Instant now, RuntimeException failure) {
        Duration wait = backoff(attempt.getCleanupAttempts());
        attempts.rescheduleCleanup(attempt.getId(), token, AttemptEntity.CLEANUP_PENDING, now.plus(wait),
                "CLEANUP_RETRY_PENDING");
        log.warn("Cleanup of attempt {} failed and is retried in {} ms", attempt.getId(), wait.toMillis(),
                failure);
    }

    final Duration backoff(int attemptCount) {
        int exponent = Math.min(Math.max(0, attemptCount - 1), MAX_BACKOFF_EXPONENT);
        long grown = properties.getCleanupInitialBackoff().toMillis() * (long) Math.pow(2, exponent);
        return Duration.ofMillis(Math.min(properties.getCleanupMaxBackoff().toMillis(), Math.max(grown, 0L)));
    }
}
