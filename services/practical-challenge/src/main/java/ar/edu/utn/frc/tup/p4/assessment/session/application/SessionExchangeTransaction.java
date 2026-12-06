package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.JcsCanonicalizer;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentConsentEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import ar.edu.utn.frc.tup.p4.sql.git.SqlGitExchangeSupport;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The part of the exchange that must be atomic (SES-002, SES-003): consuming the
 * pairing code, re-checking the attempt and opening the session. Any refusal rolls
 * the whole transaction back, so a rejected exchange never burns the code.
 */
@Component
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects"})
public class SessionExchangeTransaction {

    /** Bytes in a kibibyte, for the limits. */
    private static final long KIB = 1024L;

    /** Serializes the canonical stack snapshot stored with the session. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Largest accepted batch: 1 MiB (CON-204). */
    private static final long MAX_BATCH_BYTES = KIB * KIB;

    /** Most events in a batch (CON-204). */
    private static final int MAX_EVENTS_PER_BATCH = 500;

    /** Largest payload of one event: 256 KiB (CON-204). */
    private static final long MAX_PAYLOAD_BYTES = 256 * KIB;

    /** Pairing codes. */
    private final PairingCodeService pairingCodes;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Sessions and consents. */
    private final SessionStore sessions;

    /** Eligibility rule of the environment (mocked until HU-24). */
    private final EnvironmentEligibilityPort eligibility;

    /** Deadline of the attempts (mocked until T03). */
    private final AttemptDeadlinePort deadlines;

    /** Close of the attempts (mocked until HU-25 and HU-26). */
    private final AttemptClosePort closes;

    /** Stack and AI policy of the challenge (mocked until T02). */
    private final ChallengeEnvironmentPort environment;

    /** Git remote of the session (mocked until E04). */
    private final GitRemotePort gitRemote;

    /** Requests platform assessment credentials. */
    private final AssessmentAccessTokenIssuerPort accessTokens;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Time source. */
    private final Clock clock;

    /** Stack and answer path of the SQL attempts answered in Git; absent when the SQL module is not wired. */
    private SqlGitExchangeSupport sqlGit;

    /** Reads the usage budget counters of the attempt; absent when the assistant module is not wired. */
    private AssistantBudgetReader budgets;


    /**
     * Creates the transaction step.
     * @param pairingCodeService pairing codes
     * @param attemptRepository attempts of the students
     * @param sessionStore sessions and consents
     * @param ports the ports of the exchange dependencies
     * @param accessTokenIssuer issues platform assessment credentials
     * @param assessmentProperties module configuration
     * @param timeSource time source
     */
    public SessionExchangeTransaction(PairingCodeService pairingCodeService, AttemptJpaRepository attemptRepository,
            SessionStore sessionStore, ExchangePorts ports, AssessmentAccessTokenIssuerPort accessTokenIssuer,
            AssessmentProperties assessmentProperties, Clock timeSource) {
        this.pairingCodes = pairingCodeService;
        this.attempts = attemptRepository;
        this.sessions = sessionStore;
        this.eligibility = ports.eligibility();
        this.deadlines = ports.deadlines();
        this.closes = ports.closes();
        this.environment = ports.environment();
        this.gitRemote = ports.gitRemote();
        this.accessTokens = accessTokenIssuer;
        this.properties = assessmentProperties;
        this.clock = timeSource;
    }

    /**
     * Wires the support of the SQL attempts answered in Git. Optional so isolated tests can build this step without it.
     * @param support the support
     */
    @Autowired(required = false)
    public void setSqlGit(SqlGitExchangeSupport support) {
        this.sqlGit = support;
    }

    /**
     * Wires the reader of the assistant usage budget. Optional so isolated tests can build this step without it.
     * @param reader the reader
     */
    @Autowired(required = false)
    public void setBudgets(AssistantBudgetReader reader) {
        this.budgets = reader;
    }

    /**
     * Opens the session of a validated exchange.
     * @param exchange the validated exchange
     * @return the session opened and the attempt and student the code belonged to
     */
    @Transactional
    public ExchangeOutcome open(ValidatedExchange exchange) {
        ConsumedPairingCode consumed = pairingCodes.consume(exchange.code());
        AttemptEntity attempt = attempts.findByIdForUpdate(consumed.attemptId())
                .orElseThrow(PairingCodeInvalidException::new);
        if (attempt.getStudentId() == null || attempt.getStudentId().isBlank()
                || attempt.getStudentLegajo() == null || attempt.getStudentLegajo().isBlank()
                || attempt.getAuthorLogin() == null || attempt.getAuthorLogin().isBlank()
                || attempt.getAuthorEmail() == null || attempt.getAuthorEmail().isBlank()) {
            throw new AttemptNotActiveException();
        }
        Instant now = clock.instant();
        if (closes.closeOf(attempt).isPresent() || attempt.isTechnicallyAborted()) {
            throw new AttemptNotActiveException();
        }
        Optional<Instant> deadline = deadlines.closeAtOf(attempt);
        Optional<Instant> academicDeadline = deadlines.deadlineOf(attempt);
        if (deadline.isEmpty()) {
            log.debug("Attempt {} has no deadline: opening an unlimited session", attempt.getId());
        }
        if (!eligibility.isEligible(attempt)) {
            throw new EnvironmentNotEligibleException();
        }
        // Resolved before the session is created: with T02 unavailable the exchange fails
        // as before, and the stack the response delivers is also the stored snapshot.
        // An SQL attempt answered in Git runs no project toolchain on the student machine; its
        // stack may still carry the optional runner image the Desktop pulls for the local trial.
        boolean sqlAnswerInGit = attempt.answersInGitWithPinnedKey();
        Map<String, Object> stack = sqlAnswerInGit ? sqlGit.stackOf(attempt)
                : environment.stackOf(attempt);
        UUID sessionId = UUID.randomUUID();
        Optional<AssessmentSessionEntity> active = sessions.lockActive(attempt.getId());
        active.ifPresent(old -> {
            old.supersede(sessionId, now);
            sessions.update(old);
        });
        Optional<AssessmentSessionEntity> previous = active.isPresent() ? active : sessions.latestOf(attempt.getId());
        sessions.saveConsent(AssessmentConsentEntity.builder()
                .sessionId(sessionId)
                .attemptId(attempt.getId())
                .studentId(attempt.getStudentId())
                .consentVersion(exchange.consent().version())
                .acceptedAt(exchange.consent().acceptedAt())
                .textHash(exchange.consent().textHash())
                .recordedAt(now)
                .build());
        Instant expiresAt = tokenExpiry(now, deadline);
        AssessmentAccessToken issued = accessTokens.issue(attempt.getStudentId(), attempt.getId(), expiresAt);
        expiresAt = issued.expiresAt();
        AssessmentSessionEntity session = sessions.save(AssessmentSessionEntity.builder()
                .id(sessionId)
                .attemptId(attempt.getId())
                .studentId(attempt.getStudentId())
                .activeAttemptId(attempt.getId())
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE)
                .deviceKeyId(exchange.deviceKey().keyId())
                .devicePublicKey(exchange.deviceKey().spkiBase64())
                .totalDeadlineAt(deadline.orElse(null))
                .installId(exchange.installId())
                .appVersion(exchange.appVersion())
                .os(exchange.os())
                .tokenExpiresAt(expiresAt)
                .scopes(AssessmentSessionEntity.joinScopes(EnumSet.allOf(SessionScope.class)))
                .createdAt(now)
                .lastSignalAt(now)
                .previousSessionId(previous.map(AssessmentSessionEntity::getId).orElse(null))
                .supportsDeadlineUpload(exchange.supportsDeadlineUpload())
                .stackSnapshot(snapshotOf(stack))
                .build());
        GitRemote remote = gitRemote.remoteFor(session);
        return new ExchangeOutcome(
                result(session, issued.accessToken(), expiresAt, academicDeadline.orElse(null), attempt, stack, remote),
                consumed, previous.map(old -> new PreviousSession(old.getId(), old.getInstallId(), old.getDeviceKeyId(),
                        active.isPresent())));
    }

    /**
     * The expiry of the credential: the token lifetime capped at the deadline plus the grace,
     * rounded down to a whole second. An unlimited attempt (no deadline) is capped by the
     * token lifetime alone. Users signs it as the JWT {@code exp}, which has no
     * fraction, and refuses any other instant; rounding down never passes the cap.
     * @param now the current moment
     * @param deadline the deadline of the attempt, empty when it is unlimited
     * @return the whole-second expiry
     */
    private Instant tokenExpiry(Instant now, Optional<Instant> deadline) {
        Instant byTtl = now.plus(properties.session().tokenTtl());
        Instant byDeadline = deadline.map(cap -> cap.plus(properties.session().flushGrace())).orElse(byTtl);
        return (byTtl.isBefore(byDeadline) ? byTtl : byDeadline).truncatedTo(ChronoUnit.SECONDS);
    }

    private String snapshotOf(Map<String, Object> stack) {
        JsonNode tree = JSON.valueToTree(stack);
        return new String(JcsCanonicalizer.canonicalize(tree), StandardCharsets.UTF_8);
    }

    /**
     * The mark the exchange carries: true only for the IDE tutorial, null otherwise so the field is omitted.
     * @param attempt the attempt of the session
     * @return true for the IDE tutorial, null for any other challenge
     */
    static Boolean ideTutorialMark(AttemptEntity attempt) {
        boolean tutorial = attempt.getPracticalChallenge() != null && attempt.getPracticalChallenge().isIdeTutorial();
        return tutorial ? Boolean.TRUE : null;
    }

    private SessionExchangeResult result(AssessmentSessionEntity session, String token, Instant expiresAt,
            Instant deadline, AttemptEntity attempt, Map<String, Object> stack, GitRemote repo) {
        return new SessionExchangeResult(session.getId(), token, expiresAt,
                attempt.getId(), deadline,
                session.getDeviceKeyId(), session.getDevicePublicKey(),
                properties.session().heartbeatIntervalSec(), repo, attempt.getAuthorLogin(), attempt.getAuthorEmail(),
                stack, environment.aiPolicyOf(attempt),
                new SessionLimits(MAX_BATCH_BYTES, MAX_EVENTS_PER_BATCH, MAX_PAYLOAD_BYTES,
                        properties.session().flushGrace().toSeconds()),
                attempt.answersInGitWithPinnedKey() ? SessionExchangeResult.KIND_SQL
                        : SessionExchangeResult.KIND_WORKSPACE,
                attempt.answersInGitWithPinnedKey() ? sqlGit.answerPathOf(attempt) : null,
                true, attempt.requiresActivation(),
                attempt.isTechnicallyAborted() ? "ABORTED"
                        : attempt.isActivated() ? "ACTIVE"
                                : attempt.requiresActivation() ? "PENDING" : "NOT_REQUIRED",
                attempt.getActivatedAt(), AttemptMode.of(attempt.getAttemptMode()).name(),
                StudentKeyMode.requiresStudentKey(attempt),
                budgets == null ? null : budgets.of(attempt).orElse(null),
                ideTutorialMark(attempt));
    }
}
