package com.utn.socialnotifications.bienestar.model;

/**
 * Wellbeing states of a student in a course, as defined by the product: sad, neutral and happy.
 *
 * <p>The values are part of the read API contract, so they keep their Spanish names on purpose.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum WellbeingState {

    /** The student is behind: needs attention. */
    TRISTE,

    /** The student is on track, with room to improve. */
    NEUTRO,

    /** The student is doing well. */
    FELIZ
}
