package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentValidatorPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKey;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKeyParser;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SourceRateLimiter;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Exchanges a pairing code for an assessment session (SES-002).
 *
 * <p>The steps run in this order, so a rejected request never burns the code: the
 * contract version, the rate limit of the source, the body, the consent, and only
 * then the atomic step that consumes the code and opens the session, replacing the
 * active session of the attempt if there is one (SES-003). The events are appended
 * after the commit.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.CouplingBetweenObjects"})
public class SessionExchangeService {

    /** Largest length of the app version and of the operating system, as stored. */
    private static final int MAX_TEXT_LENGTH = 100;

    /** Checks the contract header. */
    private final ContractVersionPolicy contractVersions;

    /** Limits the requests of each source. */
    private final SourceRateLimiter rateLimiter;

    /** Reads the device keys. */
    private final DeviceKeyParser deviceKeys;

    /** Checks the consent (mocked until HU-03). */
    private final ConsentValidatorPort consentValidator;

    /** The atomic step that opens the session. */
    private final SessionExchangeTransaction transaction;

    /** Appends and counts the session events. */
    private final SessionEvents events;

    /**
     * Creates the service.
     * @param contractVersionPolicy checks the contract header
     * @param sourceRateLimiter limits the requests of each source
     * @param deviceKeyParser reads the device keys
     * @param consentValidatorPort checks the consent
     * @param exchangeTransaction the atomic step that opens the session
     * @param sessionEvents appends and counts the session events
     */
    public SessionExchangeService(ContractVersionPolicy contractVersionPolicy, SourceRateLimiter sourceRateLimiter,
            DeviceKeyParser deviceKeyParser,
            ConsentValidatorPort consentValidatorPort, SessionExchangeTransaction exchangeTransaction,
            SessionEvents sessionEvents) {
        this.contractVersions = contractVersionPolicy;
        this.rateLimiter = sourceRateLimiter;
        this.deviceKeys = deviceKeyParser;
        this.consentValidator = consentValidatorPort;
        this.transaction = exchangeTransaction;
        this.events = sessionEvents;
    }

    /**
     * Exchanges a pairing code for a session.
     * @param contractVersion value of the {@code X-Assessment-Contract} header, possibly null
     * @param source the source of the request, normally its IP address
     * @param command what the app sent
     * @return the session and its token
     */
    public SessionExchangeResult exchange(String contractVersion, String source, ExchangeCommand command) {
        contractVersions.require(contractVersion);
        rateLimiter.acquire(source);
        ValidatedExchange validated = validate(command);
        consentValidator.validate(command.consent());
        ExchangeOutcome outcome = open(validated);
        releaseAllowance(source);
        publish(validated, outcome);
        return outcome.result();
    }

    // A valid code proves the caller is no guesser: the request goes back to the source's allowance,
    // so only failed exchanges are limited (S3-HU16). A failure here only means the request stays
    // counted until it leaves the window; the exchange itself already succeeded.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void releaseAllowance(String source) {
        try {
            rateLimiter.release(source);
        } catch (RuntimeException failure) {
            log.warn("The exchange allowance of a source could not be given back: {}",
                    failure.getClass().getSimpleName());
        }
    }

    // The unique active slot of the attempt backs the lock up: if two requests still collide
    // on it, the loser runs once more, finds the winner and replaces it (its code was rolled
    // back with the failed transaction).
    @SuppressWarnings("PMD.PreserveStackTrace")
    private ExchangeOutcome open(ValidatedExchange validated) {
        try {
            return transaction.open(validated);
        } catch (DataIntegrityViolationException collision) {
            try {
                return transaction.open(validated);
            } catch (DataIntegrityViolationException again) {
                throw new PairingCodeIssueConflictException();
            }
        }
    }

    private ValidatedExchange validate(ExchangeCommand command) {
        requireText(command.code(), "code", "code");
        requireText(command.devicePublicKey(), "devicePublicKey", "device_public_key");
        requireText(command.installId(), "installId", "install_id");
        requireText(command.appVersion(), "appVersion", "app_version");
        requireText(command.os(), "os", "os");
        requireShort(command.appVersion(), "app_version");
        requireShort(command.os(), "os");
        DeviceKey deviceKey = deviceKeys.parse(command.devicePublicKey());
        return new ValidatedExchange(command.code(), deviceKey, parseInstallId(command.installId()),
                command.consent(), command.appVersion(), command.os(), command.supportsDeadlineUpload());
    }

    private static void requireText(String value, String field, String wireField) {
        if (value == null || value.isBlank()) {
            throw new InvalidExchangeRequestException(field + " is required", wireField,
                    PracticalErrorCode.VALIDATION_REQUIRED);
        }
    }

    private static void requireShort(String value, String wireField) {
        if (value.length() > MAX_TEXT_LENGTH) {
            throw new InvalidExchangeRequestException("appVersion and os are too long", wireField,
                    PracticalErrorCode.VALIDATION_TOO_LONG, Map.of("max", MAX_TEXT_LENGTH));
        }
    }

    @SuppressWarnings("PMD.PreserveStackTrace")
    private static UUID parseInstallId(String installId) {
        try {
            return UUID.fromString(installId.trim());
        } catch (IllegalArgumentException notUuid) {
            throw new InvalidExchangeRequestException("installId must be a UUID", "install_id",
                    PracticalErrorCode.VALIDATION_INVALID_FORMAT);
        }
    }

    /**
     * Appends the events of the new session. The session is already committed, so a
     * failure of the record is logged and never fails the exchange.
     * @param exchange the validated exchange
     * @param outcome the session that was opened
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void publish(ValidatedExchange exchange, ExchangeOutcome outcome) {
        UUID sessionId = outcome.result().sessionId();
        try {
            outcome.previous().filter(PreviousSession::superseded).ifPresent(old -> events.append(old.id(),
                    SessionEventTypes.SESSION_REVOKED, Map.of("reason", "SUPERSEDED")));
            events.append(sessionId, SessionEventTypes.SESSION_CONSENT_RECORDED, Map.of(
                    "consentVersion", exchange.consent().version(),
                    "acceptedAt", exchange.consent().acceptedAt().toString(),
                    "textHash", exchange.consent().textHash()));
            outcome.previous().filter(PreviousSession::superseded).ifPresent(old -> events.append(sessionId,
                    SessionEventTypes.SESSION_SUPERSEDED, supersededPayload(exchange, outcome, old)));
            events.append(sessionId, SessionEventTypes.SESSION_STARTED, startedPayload(exchange, outcome));
        } catch (RuntimeException failure) {
            // append() already swallows sink failures; this guards the payload building
            log.error("Session events of session {} could not be built: {}", sessionId,
                    failure.getClass().getSimpleName());
        }
    }

    private static Map<String, Object> startedPayload(ValidatedExchange exchange, ExchangeOutcome outcome) {
        Map<String, Object> payload = new LinkedHashMap<>(Map.of(
                "attemptId", outcome.consumed().attemptId(),
                "studentId", outcome.consumed().studentId(),
                "deviceKeyId", outcome.result().keyId(),
                "installId", exchange.installId().toString(),
                "appVersion", exchange.appVersion(),
                "os", exchange.os()));
        outcome.previous().ifPresent(old -> {
            payload.put("previousSessionId", old.id().toString());
            payload.put("deviceChanged", deviceChanged(exchange, old));
        });
        return payload;
    }

    private static Map<String, Object> supersededPayload(ValidatedExchange exchange, ExchangeOutcome outcome,
            PreviousSession old) {
        return Map.of(
                "previousSessionId", old.id().toString(),
                "reason", "NEW_PAIRING",
                "previousInstallId", old.installId().toString(),
                "newInstallId", exchange.installId().toString(),
                "previousDeviceKeyId", old.deviceKeyId(),
                "newDeviceKeyId", outcome.result().keyId(),
                "deviceChanged", deviceChanged(exchange, old));
    }

    // The device changed when the installation did; the key may change at every pairing.
    private static boolean deviceChanged(ValidatedExchange exchange, PreviousSession old) {
        return !old.installId().equals(exchange.installId());
    }
}
