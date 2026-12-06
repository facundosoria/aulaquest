package ar.edu.utn.frc.tup.p4.assessment.review.application;

import java.time.Instant;

/**
 * A review code just issued, with the signed ticket the exchange requires.
 *
 * @param code the code as shown to the teacher, {@code XXXX-XXXX}
 * @param expiresAt moment the code stops being valid
 * @param launchUri link that opens the desktop app with the code and its ticket
 * @param ticket short signed proof that an authenticated teacher session asked for the code
 */
@SuppressWarnings("PMD.CommentSize")
public record IssuedReviewSession(String code, Instant expiresAt, String launchUri, String ticket) {

    @Override
    public String toString() {
        return "IssuedReviewSession[expiresAt=" + expiresAt + "]";
    }
}
