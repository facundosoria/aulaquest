package com.utn.socialnotifications.notifications.templates.validation;

import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Checks a payload value against the {@link VariableType} declared for its variable and
 * formats it for substitution (G02-T06). Never throws: a missing, null or mismatched value
 * yields {@link Optional#empty()} so the renderer (G02-T04) applies the fallback and logs
 * the discrepancy (G02-T11), exactly as for an absent variable (BR-02, BR-03).
 *
 * <p>Variables without a declared type are {@link VariableType#STRING}, so templates
 * created before typing existed render exactly as before.</p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class VariableTypeCoercer {

    /** Zone used to turn instants into calendar dates for display. */
    static final ZoneId DISPLAY_ZONE = ZoneId.of("America/Argentina/Cordoba");

    /** Output format for {@link VariableType#DATE}. */
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Locale used to format numbers (decimal comma). */
    private static final Locale NUMBER_LOCALE = Locale.forLanguageTag("es-AR");

    /** Output pattern for {@link VariableType#NUMBER}: no grouping, up to two decimals. */
    private static final String NUMBER_PATTERN = "#0.##";

    /** Accepted textual numbers: optional sign, digits, optional decimal part with '.' or ','. */
    private static final Pattern PLAIN_NUMBER = Pattern.compile("^[+-]?\\d+([.,]\\d+)?$");

    /**
     * Validates and formats a payload value for the declared type.
     *
     * @param rawValue value taken from the event payload; may be null.
     * @param type expected type of the variable.
     * @return the text to substitute, or empty when the value is missing or does not match the type.
     */
    public Optional<String> coerce(final Object rawValue, final VariableType type) {
        if (rawValue == null || type == null) {
            return Optional.empty();
        }
        return switch (type) {
            case STRING -> Optional.of(String.valueOf(rawValue));
            case NUMBER -> toDecimal(rawValue).map(VariableTypeCoercer::formatNumber);
            case DATE -> toDate(rawValue).map(DATE_FORMAT::format);
        };
    }

    /**
     * Interprets a value as a decimal number.
     *
     * @param rawValue {@link Number} or plain numeric text.
     * @return the number, or empty when it is not one.
     */
    private static Optional<BigDecimal> toDecimal(final Object rawValue) {
        if (rawValue instanceof Number number) {
            return decimalOf(number.toString());
        }
        if (rawValue instanceof String text) {
            String trimmed = text.trim();
            if (PLAIN_NUMBER.matcher(trimmed).matches()) {
                return decimalOf(trimmed.replace(',', '.'));
            }
        }
        return Optional.empty();
    }

    /**
     * Builds a decimal from text, treating unparseable input (NaN, Infinity) as a mismatch.
     *
     * @param text numeric text.
     * @return the number, or empty when it cannot be parsed.
     */
    private static Optional<BigDecimal> decimalOf(final String text) {
        try {
            return Optional.of(new BigDecimal(text));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Formats a number with a decimal comma and at most two decimals (half-up).
     *
     * @param value number to format.
     * @return formatted text, e.g. {@code 1234,5}.
     */
    private static String formatNumber(final BigDecimal value) {
        DecimalFormat format = new DecimalFormat(NUMBER_PATTERN, DecimalFormatSymbols.getInstance(NUMBER_LOCALE));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value);
    }

    /**
     * Interprets a value as a calendar date in {@link #DISPLAY_ZONE}.
     *
     * @param rawValue java.time value, {@link Date} or ISO-8601 text.
     * @return the date, or empty when it is not one.
     */
    private static Optional<LocalDate> toDate(final Object rawValue) {
        if (rawValue instanceof String text) {
            return parseDate(text.trim());
        }
        return Optional.ofNullable(temporalToDate(rawValue));
    }

    /**
     * Converts supported java.time and legacy date objects to a local date.
     *
     * @param rawValue candidate value.
     * @return the date, or null when the type is not supported.
     */
    private static LocalDate temporalToDate(final Object rawValue) {
        if (rawValue instanceof LocalDate date) {
            return date;
        }
        if (rawValue instanceof LocalDateTime dateTime) {
            return dateTime.toLocalDate();
        }
        if (rawValue instanceof Instant instant) {
            return instant.atZone(DISPLAY_ZONE).toLocalDate();
        }
        if (rawValue instanceof OffsetDateTime offset) {
            return offset.atZoneSameInstant(DISPLAY_ZONE).toLocalDate();
        }
        if (rawValue instanceof ZonedDateTime zoned) {
            return zoned.withZoneSameInstant(DISPLAY_ZONE).toLocalDate();
        }
        if (rawValue instanceof Date legacy) {
            // getTime() instead of toInstant(): java.sql.Date throws on toInstant().
            return Instant.ofEpochMilli(legacy.getTime()).atZone(DISPLAY_ZONE).toLocalDate();
        }
        return null;
    }

    /**
     * Parses ISO-8601 text, most specific form first: instant, zoned/offset date-time,
     * local date-time, local date.
     *
     * @param text candidate text.
     * @return the date, or empty when no ISO form matches.
     */
    private static Optional<LocalDate> parseDate(final String text) {
        return tryParse(() -> Instant.parse(text).atZone(DISPLAY_ZONE).toLocalDate())
                .or(() -> tryParse(() -> ZonedDateTime.parse(text).withZoneSameInstant(DISPLAY_ZONE).toLocalDate()))
                .or(() -> tryParse(() -> LocalDateTime.parse(text).toLocalDate()))
                .or(() -> tryParse(() -> LocalDate.parse(text)));
    }

    /**
     * Runs one ISO parser, mapping a parse failure to empty.
     *
     * @param parser parser to run.
     * @return the parsed date, or empty when the text does not match that form.
     */
    private static Optional<LocalDate> tryParse(final Supplier<LocalDate> parser) {
        try {
            return Optional.of(parser.get());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
