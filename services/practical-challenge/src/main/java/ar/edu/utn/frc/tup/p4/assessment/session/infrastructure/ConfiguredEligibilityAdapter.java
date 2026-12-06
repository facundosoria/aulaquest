package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Eligibility rule (HU-24) based on immutable, provider-verified provisioning provenance.
 *
 * <p>While the workspace of an attempt is still being prepared in the background
 * (contract C3, decision D6), pairing and session exchange are allowed: an
 * authenticated session is what the desktop needs to pair, and every flow that
 * consumes repository data or accepts student writes is gated separately (the
 * Git proxy answers {@code workspace-provisioning}, evidence and submit answer
 * {@code workspace-not-ready}). The provenance checks apply exactly as before
 * once the attempt is READY.
 */
@Component
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "false",
        matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public final class ConfiguredEligibilityAdapter implements EnvironmentEligibilityPort {

    /** Strict canonical GitHub repository URL accepted as immutable provenance. */
    private static final java.util.regex.Pattern GITHUB_REPOSITORY = java.util.regex.Pattern.compile(
            "https://github\\.com/[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?/[A-Za-z0-9_.-]+/?");

    /** Immutable, provider-verified provenance bindings by attempt. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /**
     * Creates the adapter.
     * @param bindingRepository immutable provenance records
     */
    public ConfiguredEligibilityAdapter(AttemptTemplateBindingJpaRepository bindingRepository) {
        this.bindings = bindingRepository;
    }

    @Override
    public boolean isEligible(AttemptEntity attempt) {
        if (attempt == null || attempt.getId() == null || attempt.getId().isBlank()
                || attempt.isTechnicallyAborted() || attempt.getStatus() != AttemptStatus.IN_PROGRESS
                || !present(attempt.getStudentId()) || !present(attempt.getStudentLegajo())
                || !present(attempt.getAuthorLogin()) || !present(attempt.getAuthorEmail())
                || attempt.getPracticalChallenge() == null || !present(attempt.getCourseCohortId())) {
            return false;
        }
        // A workspace being prepared is eligible for pairing (contract C3, decision D6); the
        // data plane is gated separately. Anything else needs the verified provenance.
        return attempt.getProvisioningStatus() == ProvisioningStatus.PROVISIONING
                || validRepositoryUrl(attempt.getRepositoryUrl())
                && bindings.findById(attempt.getId()).filter(binding -> matches(attempt, binding)).isPresent();
    }

    private boolean matches(AttemptEntity attempt, AttemptTemplateBindingEntity binding) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        return attempt.getId().equals(binding.getAttemptId())
                && present(binding.getTemplateRepository()) && validRepositoryUrl(binding.getTemplateRepository())
                && sha1(binding.getTemplateCommitSha())
                && binding.getTemplateCommitSha().equals(binding.getSanitizedTemplateCommitSha())
                && sha1(binding.getWorkspaceCommitSha()) && sha1(binding.getTreeSha())
                && binding.getStatementHash() != null && binding.getStatementHash().matches("[a-fA-F0-9]{64}")
                && binding.getVerifiedAt() != null
                && binding.getTemplateCommitSha().equals(challenge.getVersionCommitSha())
                && binding.getSanitizedTemplateCommitSha().equals(challenge.getSanitizedTemplateCommitSha())
                && binding.getTemplateRepository().equals(challenge.getRepositoryUrl());
    }

    private boolean validRepositoryUrl(String value) {
        return value != null && GITHUB_REPOSITORY.matcher(value).matches();
    }

    private boolean sha1(String value) {
        return value != null && value.matches("[a-fA-F0-9]{40}");
    }

    private boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
