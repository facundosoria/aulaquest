package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeGenerator;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * One atomic try at issuing a pairing code. The whole sequence (ownership, state,
 * eligibility, limit and insert) runs in one transaction that holds the lock of the
 * attempt row, so concurrent requests for the same attempt go one after the other:
 * none can slip past the limit, and none can race for the live code.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PairingCodeIssuer {

    /** How many different codes are drawn before giving up on hash collisions. */
    private static final int MAX_DRAWS = 5;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Pairing codes already issued. */
    private final PairingCodeStore codes;

    /** Eligibility rule of the environment (mocked until HU-24). */
    private final EnvironmentEligibilityPort eligibility;

    /** Close of the attempts; its expiry side needs the T03 deadline. */
    private final AttemptClosePort closes;

    /** Source of new codes. */
    private final PairingCodeGenerator generator;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Organization guard for the attempt named by a private HTTP request. */
    private OrganizationAccess organizationAccess;

    /**
     * Creates the issuer.
     * @param attemptRepository attempts of the students
     * @param codeStore pairing codes already issued
     * @param eligibilityPort eligibility rule of the environment
     * @param closePort close of the attempts
     * @param codeGenerator source of new codes
     * @param assessmentProperties module configuration
     * @param timeSource time source
     */
    public PairingCodeIssuer(AttemptJpaRepository attemptRepository, PairingCodeStore codeStore,
            EnvironmentEligibilityPort eligibilityPort, AttemptClosePort closePort,
            PairingCodeGenerator codeGenerator, AssessmentProperties assessmentProperties, Clock timeSource) {
        this.attempts = attemptRepository;
        this.codes = codeStore;
        this.eligibility = eligibilityPort;
        this.closes = closePort;
        this.generator = codeGenerator;
        this.properties = assessmentProperties;
        this.clock = timeSource;
    }

    /**
     * Wires tenant ownership without changing direct service tests.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Issues a pairing code for an attempt, replacing the one it had. The checks run
     * in this order: the attempt is the caller's, it is in progress, its environment
     * is eligible and the attempt is under the code limit.
     * @param attemptId the attempt to open in the app
     * @param callerId the student asking, as identified by the gateway
     * @return the code with its expiry and launch link
     * @throws AssessmentAccessDeniedException when the attempt does not exist or is not the caller's
     * @throws AttemptNotActiveException when the attempt was submitted or its deadline passed
     * @throws EnvironmentNotEligibleException when the environment is not enabled for the attempt
     * @throws PairingCodeRateLimitedException when the attempt asked for too many codes
     * @throws PairingCodeIssueConflictException when no free code could be drawn
     */
    @Transactional
    public IssuedPairingCode issueOnce(String attemptId, String callerId) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> missingAttempt());
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        if (!AttemptOwnership.isOwner(attempt, callerId)) {
            throw new AssessmentAccessDeniedException();
        }
        Instant now = clock.instant();
        if (closes.closeOf(attempt).isPresent() || attempt.isTechnicallyAborted()) {
            throw new AttemptNotActiveException();
        }
        if (!eligibility.isEligible(attempt)) {
            throw new EnvironmentNotEligibleException();
        }
        enforceLimit(attemptId, now);
        return store(attempt, now);
    }

    private RuntimeException missingAttempt() {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new AssessmentAccessDeniedException();
    }

    private IssuedPairingCode store(AttemptEntity attempt, Instant now) {
        Instant expiresAt = now.plus(properties.pairingCodeTtl());
        for (int draw = 0; draw < MAX_DRAWS; draw++) {
            String code = generator.generate();
            if (codes.storeReplacingLive(attempt.getId(), attempt.getStudentId(), code, now, expiresAt)) {
                String displayed = PairingCodeFormat.display(code);
                return new IssuedPairingCode(displayed, expiresAt,
                        properties.launchScheme() + "://pair?code=" + displayed);
            }
        }
        throw new PairingCodeIssueConflictException();
    }

    private void enforceLimit(String attemptId, Instant now) {
        Instant windowStart = now.minus(properties.codeLimitWindow());
        if (codes.countIssuedSince(attemptId, windowStart) < properties.maxCodesPerAttempt()) {
            return;
        }
        long retryAfter = codes.oldestIssuedSince(attemptId, windowStart)
                .map(oldest -> Duration.between(now, oldest.plus(properties.codeLimitWindow())))
                .map(PairingCodeIssuer::wholeSecondsAtLeastOne)
                .orElse(1L);
        throw new PairingCodeRateLimitedException(retryAfter);
    }

    private static long wholeSecondsAtLeastOne(Duration wait) {
        long seconds = wait.isNegative() ? 0 : wait.getSeconds() + (wait.getNano() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
