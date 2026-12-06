package com.utn.socialnotifications.chat.service;

import java.util.regex.Pattern;

/**
 * Detects mentions of {@code @agente} in chat messages (HU 5/4 - T01, RF-IA-02).
 * Only standalone mentions (case-insensitive) are matched.
 */
public final class AgentMentionParser {

    /** Regex matching standalone {@code @agente} case-insensitively, surrounded by boundaries or punctuation. */
    private static final Pattern AGENT_MENTION_PATTERN =
            Pattern.compile("(?i)(?:^|[\\s.,;:¡!¿?()'\"])@agente(?=$|[\\s.,;:¡!¿?()'\"])");

    private AgentMentionParser() {
        // Utility class.
    }

    /**
     * Checks if the given content contains a standalone {@code @agente} mention.
     *
     * @param content message body.
     * @return true if @agente is mentioned; false otherwise.
     */
    public static boolean mentionsAgent(final String content) {
        if (content == null || content.isBlank()) {
            return false;
        }
        return AGENT_MENTION_PATTERN.matcher(content).find();
    }
}
