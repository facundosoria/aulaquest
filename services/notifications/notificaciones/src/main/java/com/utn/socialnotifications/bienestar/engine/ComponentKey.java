package com.utn.socialnotifications.bienestar.engine;

/**
 * Keys of the four components that make up the score, in the exact shape the read API publishes.
 *
 * <p>Lives and constancy travel together as one component, {@link #VIDAS_CONSTANCIA}, but the
 * weakest selector looks at both halves separately.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ComponentKey {

    /** Mandatory challenges completed over the ones available today. */
    AVANCE,

    /** Recent experience compared with the course. */
    XP,

    /** Lives kept plus weekly constancy. */
    VIDAS_CONSTANCIA,

    /** How the student uses the AI tutor. */
    IA
}
