package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.ManualAlertRequestDto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Fingerprint of what a manual alert sends, stored next to its
 * Idempotency-Key: a repeated key with another fingerprint is a different
 * request, not a replay (#11865).
 */
final class ManualAlertFingerprint {

    /** Digest of the fingerprint. */
    private static final String HASH_ALGORITHM = "SHA-256";

    /** Static rules only: it must not be instantiated. */
    private ManualAlertFingerprint() {
    }

    /**
     * Hashes the request; each part carries its length, so text moved
     * between title and message changes the result.
     * @param courseId trimmed course identifier
     * @param request the alert request
     * @param chosen the chosen students, without nulls or repetitions
     * @return SHA-256 of the normalized request, in lowercase hex
     */
    static String of(final String courseId, final ManualAlertRequestDto request, final List<UUID> chosen) {
        final String students = chosen.stream().map(UUID::toString).sorted().collect(Collectors.joining(","));
        final String canonical = Stream.of(courseId, request.getTitle().trim(), request.getMessage().trim(),
                        request.getRecipients().name(), students)
                .map(part -> part.length() + ":" + part)
                .collect(Collectors.joining("|"));
        try {
            final MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(HASH_ALGORITHM + " is not available", ex);
        }
    }
}
