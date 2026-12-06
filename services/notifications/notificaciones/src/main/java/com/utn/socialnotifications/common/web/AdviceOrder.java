package com.utn.socialnotifications.common.web;

import org.springframework.core.Ordered;

/**
 * Precedence of the error advices. Spring asks the advices in this order and the first one with a
 * matching handler wins, so every feature advice runs before {@link GlobalExceptionHandler}, whose
 * catch-all would otherwise shadow them.
 */
public final class AdviceOrder {

    /** Chat retention endpoints. */
    public static final int RETENTION = Ordered.HIGHEST_PRECEDENCE;

    /** Send path of chat messages. */
    public static final int MESSAGES = Ordered.HIGHEST_PRECEDENCE + 10;

    /** Chat directory. */
    public static final int DIRECTORY = Ordered.HIGHEST_PRECEDENCE + 20;

    /** Chat conversations, scoped to the chat package. */
    public static final int CONVERSATIONS = Ordered.HIGHEST_PRECEDENCE + 30;

    /** The global catch-all, always last. */
    public static final int GLOBAL = Ordered.LOWEST_PRECEDENCE;

    private AdviceOrder() {
        // Constants only.
    }
}
