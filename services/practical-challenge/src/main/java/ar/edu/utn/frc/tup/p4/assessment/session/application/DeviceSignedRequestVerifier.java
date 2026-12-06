package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKey;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeviceKeyParser;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/** Validates a fresh, ordered Ed25519 request signed by the paired device. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class DeviceSignedRequestVerifier {

    /** Parses paired device public keys and request signatures. */
    private final DeviceKeyParser deviceKeys;

    /** Provides the configured signature time window. */
    private final AssessmentProperties properties;

    /** Provides the current time. */
    private final Clock clock;

    /** Creates the verifier.
     * @param keyParser parses paired device keys and signatures
     * @param assessmentProperties module security configuration
     * @param timeSource current time
     */
    public DeviceSignedRequestVerifier(DeviceKeyParser keyParser, AssessmentProperties assessmentProperties,
            Clock timeSource) {
        this.deviceKeys = keyParser;
        this.properties = assessmentProperties;
        this.clock = timeSource;
    }

    /** Validates shape, anti-replay time, and the signed request.
     * @param session session holding the paired device key
     * @param signedAt timestamp exactly as supplied by the device
     * @param signature base64 Ed25519 signature
     * @param signedPrefix purpose-specific signed content prefix
     * @return the validated signing instant
     */
    public Instant verify(AssessmentSessionEntity session, String signedAt, String signature,
            String signedPrefix) {
        return check(session.getId(), session.getDevicePublicKey(), session.getLastRefreshSignedAt(), signedAt,
                signature, signedPrefix);
    }

    /** Validates shape, time window and the signed request, without the order of the renewals. It is
     * for idempotent operations (submit, S3-HU16), where a repeat does no harm and must not move or
     * depend on the renewal order that protects the refresh.
     * @param sessionId session the request names, signed into the text
     * @param devicePublicKey paired device key of that session
     * @param signedAt timestamp exactly as supplied by the device
     * @param signature base64 Ed25519 signature
     * @param signedPrefix purpose-specific signed content prefix
     * @return the validated signing instant
     */
    public Instant verifyFresh(UUID sessionId, String devicePublicKey, String signedAt, String signature,
            String signedPrefix) {
        return check(sessionId, devicePublicKey, null, signedAt, signature, signedPrefix);
    }

    /** Validates shape, time window and a signature over an exact text the caller composed. It serves a purpose
     * that binds more than the session: the deadline upload of a sealed commit also binds the attempt and the
     * commit, so its text cannot be replayed as a submit proof.
     * @param devicePublicKey paired device key
     * @param signedAt timestamp exactly as supplied by the device
     * @param signature base64 Ed25519 signature
     * @param signedText the exact UTF-8 text the device signed
     * @return the validated signing instant
     */
    public Instant verifyFreshText(String devicePublicKey, String signedAt, String signature, String signedText) {
        return checkSignature(devicePublicKey, null, signedAt, signature, signedText);
    }

    private Instant check(UUID sessionId, String devicePublicKey, Instant lastSignedAt, String signedAt,
            String signature, String signedPrefix) {
        return checkSignature(devicePublicKey, lastSignedAt, signedAt, signature,
                signedPrefix + sessionId + "\n" + signedAt);
    }

    @SuppressWarnings("PMD.UseObjectForClearerAPI")
    private Instant checkSignature(String devicePublicKey, Instant lastSignedAt, String signedAt, String signature,
            String signedText) {
        if (signedAt == null || signedAt.isBlank()) {
            throw new InvalidExchangeRequestException("signedAt is required", "signed_at",
                    PracticalErrorCode.VALIDATION_REQUIRED);
        }
        if (signature == null || signature.isBlank()) {
            throw new InvalidExchangeRequestException("signature is required", "signature",
                    PracticalErrorCode.VALIDATION_REQUIRED);
        }
        Instant signedInstant;
        try {
            signedInstant = Instant.parse(signedAt);
        } catch (DateTimeParseException invalid) {
            throw new InvalidExchangeRequestException("signedAt must be an ISO-8601 instant", invalid, "signed_at",
                    PracticalErrorCode.VALIDATION_INVALID_FORMAT);
        }
        Instant now = clock.instant();
        Duration skew = Duration.between(signedInstant, now).abs();
        boolean replay = lastSignedAt != null && !signedInstant.isAfter(lastSignedAt);
        if (skew.compareTo(properties.session().refreshMaxSkew()) > 0 || replay) {
            throw new SignatureInvalidException();
        }
        DeviceKey key = deviceKeys.parse(devicePublicKey);
        if (!key.verify(signedText.getBytes(StandardCharsets.UTF_8), deviceKeys.decodeSignature(signature))) {
            throw new SignatureInvalidException();
        }
        return signedInstant;
    }
}
