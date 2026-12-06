package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.Optional;

/**
 * Resolves the upstream repository of an attempt from trusted state (GIT-002). The
 * client never names the repository: the proxy looks it up by the attempt of the
 * authenticated session, so a request cannot reach another attempt's repository.
 */
public interface AssessmentRepositoryPort {

    /**
     * Resolves the upstream repository of an attempt.
     * @param attemptId the attempt of the authenticated session
     * @return the repository binding, or empty when the attempt has no repository
     * @throws GitProxyException when the binding cannot be resolved yet
     */
    Optional<GitUpstreamRepository> resolve(String attemptId);
}
