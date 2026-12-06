package com.utn.socialnotifications.chat.moderation.dto;

import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;

/**
 * Immutable result holding the verdict of Capa 1 lexical filter scanning.
 *
 * @param status final local filter verdict (ALLOWED, SUSPECT, BLOCKED_LOCAL).
 * @param matchedTerm matched term or regex pattern string, if any.
 * @param matchedCategory category of the matched term, if any.
 */
public record LexicalFilterResult(
    LocalFilterStatus status,
    String matchedTerm,
    TermCategory matchedCategory
) {
    /**
     * Creates a clean ALLOWED result with no matched terms.
     *
     * @return clean result.
     */
    public static LexicalFilterResult allowed() {
        return new LexicalFilterResult(LocalFilterStatus.ALLOWED, null, null);
    }
}
