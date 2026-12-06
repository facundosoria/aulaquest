package com.utn.socialnotifications.bienestar.message;

import java.util.Objects;

/**
 * Chosen profile message variant, already resolved.
 *
 * @param templateKey template key that was used.
 * @param variant variant number that was used.
 * @param text resolved text, without markers.
 */
public record SelectedMessage(String templateKey, Integer variant, String text) {

    /**
     * Validates the selection.
     *
     * @param templateKey template key.
     * @param variant variant number.
     * @param text resolved text.
     */
    public SelectedMessage {
        Objects.requireNonNull(templateKey, "templateKey must not be null");
        Objects.requireNonNull(variant, "variant must not be null");
        Objects.requireNonNull(text, "text must not be null");
    }
}
