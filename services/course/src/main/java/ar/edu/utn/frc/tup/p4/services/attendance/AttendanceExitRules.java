package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** Rules and random values shared by the services of the exit QR classes. */
final class AttendanceExitRules {

    /** Source of every pass token, pairing code and phone credential. */
    private static final SecureRandom RANDOM = new SecureRandom();

    private AttendanceExitRules() {
    }

    /**
     * Rejects a class that is not an exit QR class.
     *
     * @param session the class
     */
    static void requireExitClass(ClassSession session) {
        if (session.getMethod() != AttendanceMethod.QR_EXIT) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "NOT_AN_EXIT_CLASS",
                    "Only exit QR classes have exit passes");
        }
    }

    /**
     * Rejects a closed class.
     *
     * @param session the class
     */
    static void requireOpen(ClassSession session) {
        if (session.getStatus() != AttendanceClassStatus.OPEN) {
            throw new AttendanceRuleException(HttpStatus.CONFLICT, "CLASS_CLOSED", "The class is closed");
        }
    }

    /**
     * Random value written in hexadecimal, for values that travel inside a QR.
     *
     * @param bytes random bytes
     * @return the value, two characters per byte
     */
    static String randomHex(int bytes) {
        byte[] value = new byte[bytes];
        RANDOM.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }

    /**
     * Random value safe for a cookie.
     *
     * @param bytes random bytes
     * @return the value in URL-safe Base64 without padding
     */
    static String randomCookieValue(int bytes) {
        byte[] value = new byte[bytes];
        RANDOM.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    /**
     * SHA-256 of a secret, so the database never holds the secret itself.
     *
     * @param secret pairing code or phone credential
     * @return the hash in hexadecimal
     */
    static String sha256(String secret) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is not available", impossible);
        }
    }
}
