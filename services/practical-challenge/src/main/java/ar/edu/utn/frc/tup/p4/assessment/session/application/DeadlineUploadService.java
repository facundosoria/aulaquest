package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

/**
 * The deadline upload of a paired desktop (SES-019): the module must be enabled, the request must be signed
 * by the device of the current session over the attempt and the sealed commit, and the attempt must qualify,
 * in that order, so a refusal reserves nothing. The claim grants no Git write; the Git relay checks it at the
 * write and the deadline workflow freezes the commit exactly once.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class DeadlineUploadService {

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Proves the claim comes from the device of the current session. */
    private final SubmitSignatureVerifier signatures;

    /** Reserves the sealed commit. */
    private final DeadlineUploadClaimService claims;

    /**
     * Reserves the commit a paired desktop sealed at the academic deadline of its attempt.
     * @param principal the session the token filter authenticated
     * @param attemptId the attempt of the path
     * @param sessionId the session the app names, as sent
     * @param commitSha the commit the desktop sealed
     * @param signedAt the signing moment, exactly as sent
     * @param signature base64 Ed25519 signature
     * @return the claim, the existing one when the same request is replayed
     * @throws AssessmentDisabledException when the assessment environment is off
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException when
     *         nothing may be reserved
     */
    public DeadlineUploadClaim claim(SessionPrincipal principal, String attemptId, String sessionId,
            String commitSha, String signedAt, String signature) {
        if (!properties.enabled()) {
            throw new AssessmentDisabledException();
        }
        signatures.verifyDeadlineUpload(principal, attemptId, sessionId, commitSha, signedAt, signature);
        return claims.claim(attemptId, principal.sessionId(), commitSha);
    }
}
