package ar.edu.utn.frc.tup.p4.assessment.session.application;

/**
 * Limits the app must respect while it operates (CON-204), delivered with the
 * session so they can change without a new app.
 *
 * @param maxBatchBytes largest accepted batch, in bytes
 * @param maxEventsPerBatch most events in a batch
 * @param maxPayloadBytes largest payload of one event, in bytes
 * @param flushGraceSec seconds after a freeze during which the app may still flush
 */
@SuppressWarnings("PMD.CommentSize")
public record SessionLimits(long maxBatchBytes, int maxEventsPerBatch, long maxPayloadBytes, long flushGraceSec) {
}
