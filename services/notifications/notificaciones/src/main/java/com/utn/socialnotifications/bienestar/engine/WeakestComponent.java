package com.utn.socialnotifications.bienestar.engine;

/**
 * Keys the weakest selector may return.
 *
 * <p>It has one more value than {@link ComponentKey}: lives and constancy are evaluated separately,
 * so the message can point at whichever half is dragging the student down.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum WeakestComponent {

    /** Mandatory progress note. */
    AVANCE,

    /** Experience note. */
    XP,

    /** Lives sub-note of the lives and constancy component. */
    VIDAS,

    /** Constancy sub-note of the lives and constancy component. */
    CONSTANCIA,

    /** AI usage note. */
    IA
}
