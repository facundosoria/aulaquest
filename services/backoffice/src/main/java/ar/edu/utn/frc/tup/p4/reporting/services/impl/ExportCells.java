package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/**
 * Cell rules shared by the export row builders: dates and identifiers.
 */
final class ExportCells {

    /** Date and time shape of the exported cells, e.g. 08/10/2026 09:00. */
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    /** An identifier written as a UUID, which must never reach a cell. */
    private static final Pattern UUID_LIKE =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Static helpers only: it must not be instantiated. */
    private ExportCells() {
    }

    /**
     * Writes an instant in the given zone, as the screens show it.
     *
     * @param value instant to write
     * @param zone zone of the report engine
     * @return the date and time, e.g. 08/10/2026 09:00
     */
    static String formatDateTime(final OffsetDateTime value, final ZoneId zone) {
        return value.atZoneSameInstant(zone).format(DATE_TIME);
    }

    /**
     * Tells whether a text carries a UUID identifier.
     *
     * @param text any text, possibly null
     * @return true when the text contains a UUID
     */
    static boolean isIdentifier(final String text) {
        return text != null && UUID_LIKE.matcher(text).find();
    }

    /**
     * Replaces every UUID found in a text with a neutral marker.
     *
     * @param text any text, possibly null
     * @return the text without UUIDs; empty when null
     */
    static String redactIdentifiers(final String text) {
        return text == null ? "" : UUID_LIKE.matcher(text).replaceAll("[id]");
    }

    /**
     * Tells whether a name can be shown: not blank and not an identifier.
     *
     * @param name name given by a resolver, possibly null
     * @return true when the name can reach a cell
     */
    static boolean isUsableName(final String name) {
        return name != null && !name.isBlank() && !isIdentifier(name);
    }
}
