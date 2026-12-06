package ar.edu.utn.frc.tup.p4.sokoban.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Every business failure of the Sokoban subsystem with its HTTP status and Problem Details {@code type} slug.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum SokobanError {

    /** The challenge does not exist, or belongs to another professor. */
    CHALLENGE_NOT_FOUND(HttpStatus.NOT_FOUND, "challenge-not-found"),

    /** The professor has not configured the level yet. */
    LEVEL_NOT_CONFIGURED(HttpStatus.NOT_FOUND, "sokoban-level-not-configured"),

    /** The student has not started an attempt. */
    ATTEMPT_NOT_STARTED(HttpStatus.NOT_FOUND, "sokoban-attempt-not-started"),

    /** The gate does not belong to the level of the challenge. */
    GATE_NOT_FOUND(HttpStatus.NOT_FOUND, "sokoban-gate-not-found"),

    /** The level sent by the professor is structurally invalid. */
    INVALID_LEVEL(HttpStatus.BAD_REQUEST, "invalid-sokoban-level"),

    /** The direction is not one of up, down, left or right. */
    INVALID_MOVE(HttpStatus.BAD_REQUEST, "invalid-move"),

    /** The submitted snippet exceeds the accepted size. */
    INVALID_GATE_ATTEMPT(HttpStatus.BAD_REQUEST, "invalid-gate-attempt"),

    /** Moving in the sent direction does not land on the gate being attempted. */
    GATE_POSITION_MISMATCH(HttpStatus.CONFLICT, "gate-position-mismatch");

    /** HTTP status of the response. */
    private final HttpStatus status;

    /** Slug appended to the shared error {@code type} prefix. */
    private final String slug;

    SokobanError(HttpStatus httpStatus, String typeSlug) {
        this.status = httpStatus;
        this.slug = typeSlug;
    }

    /**
     * Returns the HTTP status of the failure.
     * @return the status
     */
    public HttpStatus status() {
        return status;
    }

    /**
     * Returns the Problem Details type slug.
     * @return the slug
     */
    public String slug() {
        return slug;
    }
}
