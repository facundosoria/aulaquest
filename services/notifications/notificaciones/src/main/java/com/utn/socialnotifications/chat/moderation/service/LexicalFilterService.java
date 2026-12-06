package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;

/**
 * Service managing Capa 1 in-memory Aho-Corasick automaton
 * and regex pattern scanning.
 */
public interface LexicalFilterService {

    /**
     * Scans normalized text against the in-memory
     * Aho-Corasick automaton and regex patterns.
     *
     * @param normalizedText normalized input text.
     * @return filter result verdict (ALLOWED, SUSPECT, BLOCKED_LOCAL).
     */
    LexicalFilterResult scanText(String normalizedText);

    /**
     * Reloads in-memory Aho-Corasick automaton and regex patterns
     * from the database.
     */
    void reloadDictionary();
}
