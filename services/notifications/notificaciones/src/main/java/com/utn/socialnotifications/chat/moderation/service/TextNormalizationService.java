package com.utn.socialnotifications.chat.moderation.service;

/**
 * Service responsible for normalizing raw message text
 * prior to moderation scanning.
 */
public interface TextNormalizationService {

    /**
     * Normalizes raw input text by applying lowercase conversion,
     * accent removal, leet-speak substitution, camouflage character stripping,
     * and repeated character reduction.
     *
     * @param rawText original message text to normalize.
     * @return normalized text ready for dictionary scanning and hashing.
     */
    String normalize(String rawText);

    /**
     * Applies phonetic and visual letter unification for secondary scanning.
     * Unifies similar letters (v -> u, k/qu/q -> c, z -> s) without mutating
     * the primary baseline normalization.
     *
     * @param text text to phonetically normalize.
     * @return phonetically normalized text for secondary lexical scanning.
     */
    String normalizePhonetic(String text);
}
