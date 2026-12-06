package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;

/**
 * Gives the Git remote of a session. The proxy is E04; until it exists a mock
 * adapter builds the URL the proxy will have.
 */
public interface GitRemotePort {

    /**
     * Resolves the remote of a session.
     * @param session the session that was just opened
     * @return the proxy URL and the branch
     */
    GitRemote remoteFor(AssessmentSessionEntity session);
}
