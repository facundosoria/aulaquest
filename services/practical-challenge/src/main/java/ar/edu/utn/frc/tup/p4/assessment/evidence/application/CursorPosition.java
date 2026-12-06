package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Instant;
import java.util.UUID;

/**
 * The position a timeline cursor points at, the last row scanned of the previous
 * page. It is the total order of CON-502.
 *
 * @param serverTs the server timestamp
 * @param seq the sequence
 * @param stream the stream
 * @param eventId the event
 */
@SuppressWarnings("PMD.CommentSize")
public record CursorPosition(Instant serverTs, long seq, String stream, UUID eventId) {
}
