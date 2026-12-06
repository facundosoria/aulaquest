package ar.edu.utn.frc.tup.p4.attempts.model;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Reads the item instances stored on an attempt ({@code used_items}). The closure event and the
 * student views share it, so what Accounting is told was consumed and what the student sees can
 * never drift apart (issue #407).
 */
@SuppressWarnings("PMD.CommentSize")
public final class StoredItems {
    /** Wrapping characters an older row may still carry around the identifiers. */
    private static final String WRAPPING = "[\\[\\]\"]";

    private StoredItems() {
    }

    /**
     * Instances in stored order. Separators and wrapping characters are ignored, and anything
     * that is not a canonical identifier is skipped.
     *
     * @param stored comma-separated instances, or null
     * @return canonical instance identifiers, empty when none is stored
     */
    public static List<String> ids(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.replaceAll(WRAPPING, "").split(","))
                .map(String::trim)
                .filter(StoredItems::isUuid)
                .toList();
    }

    /**
     * Effects in stored order, skipping empty positions.
     *
     * @param stored comma-separated effects, or null
     * @return effects in stored order, empty when none is stored
     */
    public static List<String> effects(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(","))
                .map(String::trim)
                .filter(effect -> !effect.isEmpty())
                .toList();
    }

    private static boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }
}
