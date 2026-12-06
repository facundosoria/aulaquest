package com.utn.socialnotifications.chat.retention.service;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Calculates academic channel retention expiration dates from archive timestamps and period expressions
 * (HU 5/2 - T01, RF-CHT-08).
 *
 * <p>Supports ISO-8601 period expressions (e.g. {@code P5Y}, {@code P6M}, {@code P30D}) as well as
 * integer year strings (e.g. {@code 5}). Preserves calendar accuracy over leap years (e.g. Feb 29)
 * and differing month lengths using {@link ZoneOffset#UTC}.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "checkstyle:DesignForExtension"})
public class RetentionExpirationCalculator {

    /**
     * Calculates the expiration timestamp.
     *
     * @param courseArchivedAt instant when the course was archived.
     * @param periodExpression ISO-8601 period string (e.g. "P5Y") or integer year string.
     * @return calculated expiration instant.
     * @throws IllegalArgumentException if the expression is null, blank or invalid.
     */
    public Instant calculateExpiration(final Instant courseArchivedAt, final String periodExpression) {
        Objects.requireNonNull(courseArchivedAt, "courseArchivedAt must not be null");
        final Period period = parsePeriod(periodExpression);
        return calculateExpiration(courseArchivedAt, period);
    }

    /**
     * Calculates the expiration timestamp from a {@link Period}.
     *
     * @param courseArchivedAt instant when the course was archived.
     * @param period period to add.
     * @return calculated expiration instant.
     */
    public Instant calculateExpiration(final Instant courseArchivedAt, final Period period) {
        Objects.requireNonNull(courseArchivedAt, "courseArchivedAt must not be null");
        Objects.requireNonNull(period, "period must not be null");
        final ZonedDateTime archivedUtc = courseArchivedAt.atZone(ZoneOffset.UTC);
        final ZonedDateTime expiresUtc = archivedUtc.plus(period);
        return expiresUtc.toInstant();
    }

    /**
     * Calculates the instant when the pre-expiration warning window opens for a channel,
     * derived from the channel's expiration date minus the warning window duration (PAR-17).
     *
     * <p>A warning should be dispatched when {@code now >= warningStartsAt} and the channel
     * has not yet expired ({@code now < retentionExpiresAt}).</p>
     *
     * @param retentionExpiresAt channel retention expiration timestamp.
     * @param warningWindow pre-warning window duration.
     * @return warning start instant.
     */
    public Instant calculateWarningStartsAt(final Instant retentionExpiresAt, final Period warningWindow) {
        Objects.requireNonNull(retentionExpiresAt, "retentionExpiresAt must not be null");
        Objects.requireNonNull(warningWindow, "warningWindow must not be null");
        final ZonedDateTime expiresUtc = retentionExpiresAt.atZone(ZoneOffset.UTC);
        final ZonedDateTime warningUtc = expiresUtc.minus(warningWindow);
        return warningUtc.toInstant();
    }

    /**
     * Parses an ISO-8601 period expression or a plain year number.
     *
     * @param expression period expression.
     * @return parsed {@link Period}.
     */
    public static Period parsePeriod(final String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("Retention period expression must not be blank");
        }
        final String trimmed = expression.trim();
        try {
            if (trimmed.toUpperCase(Locale.ROOT).startsWith("P")) {
                return Period.parse(trimmed);
            }
            return Period.ofYears(Integer.parseInt(trimmed));
        } catch (DateTimeParseException | NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid retention period expression: " + expression, ex);
        }
    }
}
