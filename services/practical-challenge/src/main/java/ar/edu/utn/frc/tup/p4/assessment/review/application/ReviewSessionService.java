package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewSessionConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewExchangeResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeGenerator;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeHasher;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSourceRateLimiter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Issues the one-time code a teacher uses to open an attempt in the desktop reviewer mode and
 * exchanges it for the review token and package.
 *
 * <p>The code follows the pairing contract: only its HMAC is stored, one live code per attempt and
 * the exchange is atomic. The package carries the same stack the pairing exchange delivers, plus a
 * ZIP of the frozen submission whose SHA-256 and size the desktop verifies before extracting.</p>
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects", "checkstyle:ParameterNumber"})
public class ReviewSessionService {

    /** How many times issuing is retried when a code collides with another request. */
    private static final int MAX_TRIES = 3;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Review mode of the delivery. */
    private final ReviewModeResolver modes;

    /** Sessions and their codes. */
    private final ReviewSessionStore sessions;

    /** Code generator, shared with the pairing flow. */
    private final PairingCodeGenerator generator;

    /** Code hasher, shared with the pairing flow. */
    private final PairingCodeHasher hasher;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Review token issue and hashing. */
    private final ReviewTokenService tokens;

    /** Verified archives of the frozen submission. */
    private final ReviewArchiveService archives;

    /** Signed proof that the code was asked for from an authenticated teacher session. */
    private final ReviewTicketService tickets;

    /** Environment of the challenge, when the module is wired. */
    private final ObjectProvider<ChallengeEnvironmentPort> environments;

    /** Limits the failed exchanges of a source. */
    private final ReviewSourceRateLimiter rateLimiter;

    /** Checks the contract version the desktop speaks. */
    private final ContractVersionPolicy contractVersions;

    /** Configured public prefix of the routes. */
    private final String publicPath;

    /** How long the review code stays valid after it is issued. */
    private final Duration codeTtl;

    /** How long the review token stays valid after the exchange. */
    private final Duration tokenTtl;

    /** How much one extension adds to the token. */
    private final Duration tokenExtendBy;

    /** Absolute cap of the token lifetime from the exchange. */
    private final Duration tokenMaxTtl;

    /** Last part of the token lifetime where an extension is allowed. */
    private final Duration tokenExtendWindow;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param modeResolver review mode
     * @param sessionStore sessions and codes
     * @param codeGenerator code generator
     * @param codeHasher code hasher
     * @param assessmentProperties module configuration
     * @param tokenService review tokens
     * @param archiveService archives
     * @param ticketService signed tickets that bind a code to the teacher session
     * @param environmentPorts environments of the challenges
     * @param sourceRateLimiter failed-exchange limiter
     * @param versionPolicy contract version policy
     * @param publicApiPath configured public prefix
     * @param reviewCodeTtl code lifetime
     * @param reviewTokenTtl token lifetime
     * @param reviewTokenExtendBy how much one extension adds to the token
     * @param reviewTokenMaxTtl longest total lifetime of a token
     * @param reviewTokenExtendWindow how close to its expiry a token can be extended
     * @param timeSource time source
     */
    @SuppressWarnings({"PMD.ExcessiveParameterList", "checkstyle:ParameterNumber"})
    public ReviewSessionService(AttemptJpaRepository attemptRepository, ReviewModeResolver modeResolver,
            ReviewSessionStore sessionStore, PairingCodeGenerator codeGenerator, PairingCodeHasher codeHasher,
            AssessmentProperties assessmentProperties, ReviewTokenService tokenService,
            ReviewArchiveService archiveService, ReviewTicketService ticketService,
            ObjectProvider<ChallengeEnvironmentPort> environmentPorts,
            ReviewSourceRateLimiter sourceRateLimiter, ContractVersionPolicy versionPolicy,
            @Value("${app.api.public-path}") String publicApiPath,
            @Value("${app.assessment.review.code-ttl:PT15M}") Duration reviewCodeTtl,
            @Value("${app.assessment.review.token-ttl:PT2H}") Duration reviewTokenTtl,
            @Value("${app.assessment.review.token-extend-by:PT1H}") Duration reviewTokenExtendBy,
            @Value("${app.assessment.review.token-max-ttl:PT4H}") Duration reviewTokenMaxTtl,
            @Value("${app.assessment.review.token-extend-window:PT15M}") Duration reviewTokenExtendWindow,
            Clock timeSource) {
        this.attempts = attemptRepository;
        this.modes = modeResolver;
        this.sessions = sessionStore;
        this.generator = codeGenerator;
        this.hasher = codeHasher;
        this.properties = assessmentProperties;
        this.tokens = tokenService;
        this.archives = archiveService;
        this.tickets = ticketService;
        this.environments = environmentPorts;
        this.rateLimiter = sourceRateLimiter;
        this.contractVersions = versionPolicy;
        this.publicPath = publicApiPath;
        this.codeTtl = reviewCodeTtl;
        this.tokenTtl = reviewTokenTtl;
        this.tokenExtendBy = reviewTokenExtendBy;
        this.tokenMaxTtl = reviewTokenMaxTtl;
        this.tokenExtendWindow = reviewTokenExtendWindow;
        this.clock = timeSource;
    }

    /**
     * Issues a one-time review code for an attempt.
     * @param attemptId the attempt
     * @param teacherId the teacher who asked
     * @return the code, its expiry and its launch link
     * @throws ReviewNotAvailableException when the delivery cannot run in the desktop reviewer mode
     */
    public IssuedReviewSession issue(String attemptId, String teacherId) {
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        requireRunnable(attempt);
        stackOf(attempt);
        for (int attemptNumber = 1; attemptNumber <= MAX_TRIES; attemptNumber++) {
            String normalized = generator.generate();
            String displayed = PairingCodeFormat.display(normalized);
            try {
                String codeHash = hasher.hash(normalized);
                ReviewSessionEntity session = sessions.issue(attemptId, teacherId, codeHash,
                        clock.instant().plus(codeTtl));
                String ticket = tickets.issue(attemptId, teacherId, codeHash);
                log.info("REVIEW_CODE_ISSUED attemptId={} teacherId={} expiresAt={}", attemptId, teacherId,
                        session.getCodeExpiresAt());
                return new IssuedReviewSession(displayed, session.getCodeExpiresAt(), launchUri(displayed, ticket),
                        ticket);
            } catch (DataIntegrityViolationException collision) {
                log.warn("Issuing a review code collided with a concurrent request (try {} of {})", attemptNumber,
                        MAX_TRIES);
            }
        }
        throw new ReviewNotAvailableException("The review code could not be issued. Try again.");
    }

    /**
     * Exchanges a review code for the review token and package.
     * @param contractVersion the contract version the desktop speaks, {@code MAJOR.MINOR}
     * @param source the source of the request, normally its IP address
     * @param rawCode the code as the desktop sent it, with or without the dash
     * @param ticket the signed ticket the web handed to the teacher with the code
     * @return the token, its expiry and the package
     */
    public ReviewExchangeResponse exchange(String contractVersion, String source, String rawCode, String ticket) {
        contractVersions.require(contractVersion);
        rateLimiter.acquire(source);
        String normalized = PairingCodeFormat.normalize(rawCode).orElseThrow(ReviewCodeInvalidException::new);
        String codeHash = hasher.hash(normalized);
        // Everything the desktop needs is built before the code is consumed. A deterministic failure
        // (an oversized submission, an unavailable workspace) then leaves the code live for the
        // teacher to retry instead of burning it with nothing delivered.
        ReviewSessionEntity live = sessions.findLiveByCodeHash(codeHash)
                .orElseThrow(ReviewCodeInvalidException::new);
        if (!tickets.matches(ticket, live.getAttemptId(), live.getTeacherId(), live.getCodeHash())) {
            log.warn("REVIEW_CODE_TICKET_REFUSED attemptId={} teacherId={}", live.getAttemptId(),
                    live.getTeacherId());
            throw new ReviewCodeInvalidException();
        }
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(live.getAttemptId())
                .orElseThrow(() -> new ReviewNotAvailableException("The reviewed attempt is no longer available."));
        requireRunnable(attempt);
        Map<String, Object> stack = stackOf(attempt);
        // The exchange validated the signed ticket; this read keeps the teaching-assignment check
        // on both the reuse and the build path, without the request-scoped tenant guard.
        archives.requireReviewAccess(attempt.getId(), live.getTeacherId());
        // A second code for the same frozen submission reuses the archive an earlier code already
        // paid for; a changed commit or a changed archive policy builds it again.
        ReviewArchiveService.Archive archive = archives.reusableArchive(attempt.getId(), attempt.getSubmittedSha())
                .orElseGet(() -> archives.build(attempt.getId(), live.getTeacherId()));
        log.info("REVIEW_CODE_EXCHANGED attemptId={} teacherId={}", attempt.getId(), live.getTeacherId());
        ReviewTokenService.IssuedToken token = tokens.issue();
        Instant tokenExpiresAt = clock.instant().plus(tokenTtl);
        ReviewSessionEntity session = sessions.consumeWithArchive(codeHash, token.digest(), tokenExpiresAt,
                new ReviewSessionStore.ArchiveRow(attempt.getId(), attempt.getSubmittedSha(),
                        ReviewArchiveService.ARCHIVE_POLICY_VERSION, archive.bytes(), archive.sha256(),
                        archive.sourceReviewId()));
        rateLimiter.release(source);
        String archivePath = publicPath + "/review/sessions/" + session.getId() + "/archive";
        return new ReviewExchangeResponse(token.value(), tokenExpiresAt,
                new ReviewExchangeResponse.ReviewPackagePayload(attempt.getId(), attempt.getSubmittedSha(), stack,
                        new ReviewExchangeResponse.ReviewArchivePayload(archivePath, archive.sha256(),
                                archive.byteLength())));
    }

    /**
     * Lifecycle of the token of a review session.
     * @param session the session authenticated by its token
     * @return when it expires, when it can be extended and whether it can be extended now
     */
    public ReviewSessionStatusResponse status(ReviewSessionEntity session) {
        Instant now = clock.instant();
        Instant expiresAt = session.getTokenExpiresAt();
        Instant consumedAt = session.getConsumedAt();
        if (expiresAt == null || consumedAt == null || !expiresAt.isAfter(now)) {
            return ReviewSessionStatusResponse.inactive();
        }
        Instant extendableAt = expiresAt.minus(tokenExtendWindow);
        Instant maxExpiresAt = consumedAt.plus(tokenMaxTtl);
        boolean canExtend = !now.isBefore(extendableAt) && !expiresAt.plus(tokenExtendBy).isAfter(maxExpiresAt);
        return new ReviewSessionStatusResponse(true, expiresAt, extendableAt, canExtend, maxExpiresAt);
    }

    /**
     * Lifecycle of the live desktop review of an attempt and a teacher, for the web.
     * @param attemptId the attempt
     * @param teacherId the teacher
     * @return the status, inactive when there is no live token
     */
    public ReviewSessionStatusResponse activeStatus(String attemptId, String teacherId) {
        return sessions.findActiveToken(attemptId, teacherId, clock.instant())
                .map(this::status)
                .orElseGet(ReviewSessionStatusResponse::inactive);
    }

    /**
     * Extends the live desktop review of an attempt and a teacher by one configured step.
     * @param attemptId the attempt
     * @param teacherId the teacher
     * @return the new status
     */
    public ReviewSessionStatusResponse extendActive(String attemptId, String teacherId) {
        ReviewSessionEntity session = sessions.findActiveToken(attemptId, teacherId, clock.instant())
                .orElseThrow(() -> new ReviewSessionConflictException(
                        "There is no active desktop review to extend."));
        return extend(session);
    }

    /**
     * Extends a token by one configured step, only inside its last minutes and below its cap.
     * @param session the session authenticated by its token
     * @return the new status
     */
    public ReviewSessionStatusResponse extend(ReviewSessionEntity session) {
        Instant now = clock.instant();
        Instant expiresAt = session.getTokenExpiresAt();
        Instant consumedAt = session.getConsumedAt();
        if (expiresAt == null || consumedAt == null || !expiresAt.isAfter(now)) {
            throw new ReviewTokenInvalidException();
        }
        if (now.isBefore(expiresAt.minus(tokenExtendWindow))) {
            throw new ReviewSessionConflictException(
                    "The review can only be extended in its last " + tokenExtendWindow.toMinutes() + " minutes.");
        }
        Instant maxExpiresAt = consumedAt.plus(tokenMaxTtl);
        Instant extended = expiresAt.plus(tokenExtendBy);
        if (extended.isAfter(maxExpiresAt)) {
            throw new ReviewSessionConflictException("The review has reached its maximum duration.");
        }
        session.extendToken(extended);
        sessions.extendToken(session, extended);
        log.info("REVIEW_SESSION_EXTENDED attemptId={} teacherId={} expiresAt={}", session.getAttemptId(),
                session.getTeacherId(), extended);
        return status(session);
    }

    /**
     * Deletes the token digest of a review session. The review draft and its comments are untouched.
     * @param session the session authenticated by its token
     */
    public void revoke(ReviewSessionEntity session) {
        Instant now = clock.instant();
        session.revoke(now);
        sessions.revokeToken(session, now);
        log.info("REVIEW_SESSION_REVOKED attemptId={} teacherId={}", session.getAttemptId(),
                session.getTeacherId());
    }

    /**
     * Builds the web answer of an issued code.
     * @param issued the issued code
     * @param windowsCommand the PowerShell one-liner, or null
     * @param unixCommand the POSIX one-liner, or null
     * @return the response
     */
    public ReviewSessionResponse response(IssuedReviewSession issued, String windowsCommand, String unixCommand) {
        return new ReviewSessionResponse(issued.code(), issued.expiresAt(), issued.launchUri(),
                issued.ticket(), null, windowsCommand, unixCommand);
    }

    private void requireRunnable(AttemptEntity attempt) {
        if (attempt.getSubmittedSha() == null || attempt.getSubmittedSha().isBlank()) {
            throw new ReviewNotAvailableException("The attempt has no frozen submission to review.");
        }
        ReviewMode mode = modes.resolve(attempt);
        if (!mode.runsInDesktop()) {
            throw new ReviewNotAvailableException("This delivery cannot run in the desktop reviewer mode.");
        }
    }

    private Map<String, Object> stackOf(AttemptEntity attempt) {
        ChallengeEnvironmentPort environment = environments.getIfAvailable();
        if (environment == null) {
            throw new ReviewNotAvailableException("The review environment is not available.");
        }
        Map<String, Object> stack = environment.stackOf(attempt);
        if (stack == null || stack.isEmpty()) {
            throw new ReviewNotAvailableException("The review environment is not available.");
        }
        return stack;
    }

    private String launchUri(String displayedCode, String ticket) {
        return properties.launchScheme() + "://review?code=" + displayedCode + "&ticket=" + ticket;
    }
}
