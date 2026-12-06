package ar.edu.utn.frc.tup.p4.attempts.model;

import java.util.Objects;
import java.util.UUID;

/**
 * Who opens an attempt of which challenge, from which course node.
 *
 * @param studentId student opening the attempt
 * @param challengeId challenge of the attempt
 * @param courseId course or cohort the attempt belongs to
 * @param nodeId Roadmap node the attempt is opened from
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptTarget(UUID studentId, UUID challengeId, UUID courseId, UUID nodeId) {

    /** Requires the student and the challenge; the course and node are checked by the opening. */
    public AttemptTarget {
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(challengeId, "challengeId");
    }
}
