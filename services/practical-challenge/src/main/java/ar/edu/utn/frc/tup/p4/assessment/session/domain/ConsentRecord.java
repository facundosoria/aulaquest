package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.time.Instant;

/**
 * The consent the student accepted in the app, as sent with the exchange (SES-004).
 *
 * @param version version of the consent text the student accepted
 * @param acceptedAt moment the student accepted it
 * @param textHash hash of the consent text the student saw
 */
@SuppressWarnings("PMD.CommentSize")
public record ConsentRecord(String version, Instant acceptedAt, String textHash) {
}
