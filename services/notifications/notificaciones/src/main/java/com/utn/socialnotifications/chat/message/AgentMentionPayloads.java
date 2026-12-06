package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.model.AuthorRole;
import java.util.Locale;

/**
 * Contract helpers for {@code CHAT_AGENT_MENTIONED}. Kept off {@link AgentMentionFanout} so ArchUnit
 * R4 does not treat these static methods as fan-out calls.
 */
public final class AgentMentionPayloads {

    private AgentMentionPayloads() {
        // Helpers only.
    }

    /**
     * Maps the chat role onto the llm-service contract ({@code student | teacher}).
     *
     * @param role author role stored on the message.
     * @return contract role.
     */
    public static String contractRole(final AuthorRole role) {
        if (role == AuthorRole.PROFESSOR) {
            return "teacher";
        }
        return role == null ? "student" : role.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Cuts a text to {@code max} characters without going negative.
     *
     * @param text original text, possibly null.
     * @param max maximum length.
     * @return truncated text, or empty when null.
     */
    public static String truncate(final String text, final int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
