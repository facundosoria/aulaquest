package ar.edu.utn.frc.tup.p4.assessment.session.application;

/** Revokes the Users assessment credential bound to an attempt. */
public interface AssessmentAccessTokenRevokerPort {

    /**
     * Requests revocation of an attempt-scoped assessment token.
     * @param attemptId attempt whose token should be revoked
     */
    void revoke(String attemptId);
}
