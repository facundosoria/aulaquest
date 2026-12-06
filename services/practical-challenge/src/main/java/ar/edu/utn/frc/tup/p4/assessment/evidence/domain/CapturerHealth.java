package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;

/**
 * Health of one capture component of an attempt (6570), derived from the last
 * CAPTURE_INTERRUPTED or CAPTURE_RESUMED event the agent reported for it. A component
 * that never reported is absent, never invented: the reader shows it as unknown.
 *
 * @param component the capturer component
 * @param state {@code ACTIVE} or {@code INTERRUPTED}
 * @param reason the last reported reason, or null when the producer could not tell
 * @param observedAt when the state was last reported
 */
@SuppressWarnings("PMD.CommentSize")
public record CapturerHealth(String component, String state, String reason, Instant observedAt) {

    /** The capturer is recording. */
    public static final String STATE_ACTIVE = "ACTIVE";

    /** The capturer stopped and has not resumed. */
    public static final String STATE_INTERRUPTED = "INTERRUPTED";
}
