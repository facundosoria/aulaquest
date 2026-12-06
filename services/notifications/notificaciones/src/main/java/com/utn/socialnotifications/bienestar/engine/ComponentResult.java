package com.utn.socialnotifications.bienestar.engine;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/**
 * Score of one component, with the effective note and its contribution to the total.
 *
 * @param key component key.
 * @param note note from zero to one hundred; null when the component was excluded.
 * @param weight configured weight of the component.
 * @param contribution weight multiplied by the note; null when the component was excluded.
 * @param detail human-readable detail of the inputs used, published by the read API.
 */
@SuppressWarnings("PMD.CommentSize")
public record ComponentResult(
        ComponentKey key,
        Double note,
        BigDecimal weight,
        BigDecimal contribution,
        Map<String, Object> detail) {

    /**
     * Validates the result.
     *
     * @param key component key.
     * @param note note or null.
     * @param weight configured weight.
     * @param contribution contribution or null.
     * @param detail input detail.
     */
    public ComponentResult {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(weight, "weight must not be null");
        Objects.requireNonNull(detail, "detail must not be null");
    }

    /**
     * Returns whether the component could not be calculated and its weight was redistributed.
     *
     * @return true when the note is null.
     */
    public boolean excluded() {
        return note == null;
    }
}
