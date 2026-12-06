package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Words one plain audit value: a yes or a no, a number without trailing
 * zeros, a code by its name (a status, a role) and a date as people read it.
 */
final class AuditScalarTexts {

    /** A code such as PROFESSOR_READ_ONLY, whose words a bundle may hold. */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");

    /** A date as JSON stores it, e.g. 2026-11-14. */
    private static final Pattern ISO_DATE =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    /** An instant as JSON stores it, e.g. 2026-11-09T03:00:00Z. */
    private static final Pattern ISO_INSTANT = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}T[0-9:.]+(Z|[+-]\\d{2}:?\\d{2})");

    /** Groups of codes a plain value may belong to, tried in this order. */
    private static final List<String> CODE_GROUPS = List.of("audit.status.",
            "audit.role.", "audit.indicator.", "audit.export_type.",
            "audit.format.");

    /** Texts of the language of the report. */
    private final ReportTexts texts;

    /** Zone the instants are written in. */
    private final ZoneId zone;

    /**
     * Words the plain values of one export.
     * @param reportTexts texts of the language of the report
     * @param reportZone zone the instants are written in
     */
    AuditScalarTexts(final ReportTexts reportTexts, final ZoneId reportZone) {
        this.texts = reportTexts;
        this.zone = reportZone;
    }

    /**
     * A plain value in words.
     * @param group bundle group of the codes of its field, or null
     * @param value a boolean, a number or a text; possibly null
     * @return the words; empty when there is no value
     */
    String scalar(final String group, final Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Boolean flag) {
            return texts.get(flag ? "audit.value.yes" : "audit.value.no");
        }
        if (value instanceof BigDecimal number) {
            return number.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Double || value instanceof Float) {
            final double number = ((Number) value).doubleValue();
            return Double.isFinite(number)
                    ? BigDecimal.valueOf(number).stripTrailingZeros().toPlainString()
                    : String.valueOf(value);
        }
        return text(group, String.valueOf(value).trim());
    }

    /**
     * A code as words: "max_lives" or "MAX_LIVES" as "Max lives". A key
     * with dots, such as the setting t03.xp_penalty.enabled, stays as is.
     * @param code stored code
     * @return the readable words
     */
    static String readable(final String code) {
        if (code.contains(".")) {
            return code;
        }
        final String words = code.replace('_', ' ').trim()
                .toLowerCase(Locale.ROOT);
        return words.isEmpty() ? words
                : Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private String text(final String group, final String text) {
        final String coded = codeLabel(group, text);
        if (coded != null) {
            return coded;
        }
        if (ISO_DATE.matcher(text).matches()) {
            return dateOf(text);
        }
        if (ISO_INSTANT.matcher(text).matches()) {
            return instantOf(text);
        }
        return text;
    }

    // The words of a code in its field's group, or in the first group that
    // knows it; null when no bundle names it.
    private String codeLabel(final String group, final String code) {
        if (group != null) {
            return texts.has(group + code) ? texts.get(group + code) : null;
        }
        if (!CODE.matcher(code).matches()) {
            return null;
        }
        for (String candidate : CODE_GROUPS) {
            if (texts.has(candidate + code)) {
                return texts.get(candidate + code);
            }
        }
        return null;
    }

    private String dateOf(final String text) {
        try {
            return LocalDate.parse(text).format(texts.dateFormatter());
        } catch (DateTimeParseException notADate) {
            return text;
        }
    }

    // An instant at midnight of the report zone is a day: a date is enough.
    private String instantOf(final String text) {
        try {
            final Instant instant = OffsetDateTime.parse(text).toInstant();
            final ZonedDateTime local = instant.atZone(zone);
            return LocalTime.MIDNIGHT.equals(local.toLocalTime())
                    ? local.format(texts.dateFormatter())
                    : local.format(texts.dateTimeFormatter());
        } catch (DateTimeParseException notAnInstant) {
            return text;
        }
    }
}
