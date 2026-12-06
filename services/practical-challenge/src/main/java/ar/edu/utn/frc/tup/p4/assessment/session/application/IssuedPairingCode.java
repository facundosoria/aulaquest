package ar.edu.utn.frc.tup.p4.assessment.session.application;

import java.time.Instant;

/**
 * A pairing code just issued. The plain code exists only here and in the
 * response; it is never stored, and {@code toString} hides it so it cannot reach
 * a log by accident.
 *
 * @param code the code as shown to the student, {@code XXXX-XXXX}
 * @param expiresAt moment the code stops being valid
 * @param launchUri link that opens the desktop app with the code
 */
@SuppressWarnings("PMD.CommentSize")
public record IssuedPairingCode(String code, Instant expiresAt, String launchUri) {

    @Override
    public String toString() {
        return "IssuedPairingCode[expiresAt=" + expiresAt + "]";
    }
}
