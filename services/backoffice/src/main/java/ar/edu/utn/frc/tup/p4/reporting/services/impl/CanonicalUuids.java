package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.util.UUID;

/**
 * Tells canonical UUIDs apart, so nothing else reaches a peer of the export
 * names lookup (#254).
 */
final class CanonicalUuids {

    private CanonicalUuids() {
        // Utility class: only the static check is used.
    }

    /**
     * Whether the text is a UUID in its 36 character form, in any letter case;
     * UUID.fromString alone accepts shortened forms.
     *
     * @param value student, author or course identifier
     * @return true for a canonical UUID
     */
    static boolean isCanonical(final String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException notAUuid) {
            return false;
        }
    }
}
