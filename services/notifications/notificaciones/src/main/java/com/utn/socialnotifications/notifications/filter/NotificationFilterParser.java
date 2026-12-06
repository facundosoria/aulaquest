package com.utn.socialnotifications.notifications.filter;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.model.CategorySpecs;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceCategory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Turns the raw query parameters of {@code GET /api/notifications} into a {@link NotificationFilter}.
 *
 * <p>{@code categories} accepts repeated parameters and comma-separated values. {@code from} and
 * {@code to} are calendar days ({@code yyyy-MM-dd}) in the configured zone; both are inclusive.
 * {@code q} is handled by {@link SearchTermParser}.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class NotificationFilterParser {

    /** Map of known categories and aliases to canonical database category codes (HU-18). */
    private static final Map<String, String> CANONICAL_CATEGORIES = Map.ofEntries(
            Map.entry("CHAT", "CHAT"),
            Map.entry("MENSAJES", "CHAT"),
            Map.entry("MESSAGES", "CHAT"),
            Map.entry("CHALLENGES", "CHALLENGES"),
            Map.entry("DESAFIOS", "CHALLENGES"),
            Map.entry("COURSES", "COURSES"),
            Map.entry("NOTAS", "COURSES"),
            Map.entry("NOTES", "COURSES"),
            Map.entry("GRADES", "COURSES"),
            Map.entry("MARKET", "MARKET"),
            Map.entry("SUBASTAS", "MARKET"),
            Map.entry("AUCTIONS", "MARKET"),
            Map.entry("SYSTEM", "SYSTEM"),
            Map.entry("SISTEMA", "SYSTEM"),
            Map.entry("ACCOUNT", "ACCOUNT"),
            Map.entry("OTHER", "OTHER"),
            Map.entry("ALERTS", "ALERTS"),
            Map.entry("ALERTAS", "ALERTS")
    );

    /** Zone of the calendar days. */
    private final ZoneId timeZone;

    /** Splits the search box text. */
    private final SearchTermParser searchTermParser;

    /**
     * Creates the parser with the system clock.
     *
     * @param properties filter settings.
     */
    public NotificationFilterParser(final NotificationFilterProperties properties) {
        this(properties, Clock.systemUTC());
    }

    /**
     * Creates the parser.
     *
     * @param properties filter settings.
     * @param clock clock used to resolve searched dates without a year.
     */
    @Autowired
    public NotificationFilterParser(final NotificationFilterProperties properties, final Clock clock) {
        this.timeZone = properties.timeZone();
        this.searchTermParser = new SearchTermParser(timeZone, clock);
    }

    /**
     * Validates and converts the parameters.
     *
     * @param categories raw category parameters, may be {@code null}.
     * @param unreadOnly unread flag, may be {@code null}.
     * @param from first day, {@code yyyy-MM-dd}, may be {@code null}.
     * @param to last day, {@code yyyy-MM-dd}, may be {@code null}.
     * @param query search box text, may be {@code null}.
     * @return the filter.
     */
    public NotificationFilter parse(final List<String> categories, final Boolean unreadOnly,
                                    final String from, final String to, final String query) {
        LocalDate firstDay = day("from", from);
        LocalDate lastDay = day("to", to);
        if (firstDay != null && lastDay != null && firstDay.isAfter(lastDay)) {
            throw ApiException.invalidNotificationFilter("from must not be after to.");
        }
        return new NotificationFilter(
                codes(categories),
                Boolean.TRUE.equals(unreadOnly),
                firstDay == null ? null : startOf(firstDay),
                lastDay == null ? null : startOf(lastDay.plusDays(1)),
                searchTermParser.parse(query));
    }

    /**
     * Converts a calendar day to the instant it starts.
     *
     * @param day calendar day.
     * @return start of the day in the configured zone.
     */
    public Instant startOf(final LocalDate day) {
        return day.atStartOfDay(timeZone).toInstant();
    }

    private static Set<String> codes(final List<String> raw) {
        Set<String> codes = new LinkedHashSet<>();
        if (raw == null) {
            return codes;
        }
        raw.stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .forEach(value -> {
                    if (!CategorySpecs.isValidCode(value)) {
                        throw ApiException.invalidNotificationFilter(
                                "categories must be SCREAMING_SNAKE_CASE codes; got '" + value + "'.");
                    }
                    if (NotificationPreferenceCategory.ALL.contains(value)) {
                        // A tab of the bell: resolved against the catalog with the same rule that labels
                        // each notice, so every notice shown under the tab is found by it.
                        codes.add(value);
                        return;
                    }
                    final String pal = NotificationPreferenceCategory.toStandardCategory(value);
                    final String canonical = CANONICAL_CATEGORIES.get(value);
                    if (pal == null && canonical == null) {
                        throw ApiException.invalidNotificationFilter(
                                "Unknown category '" + value + "'.");
                    }
                    if (NotificationPreferenceCategory.SISTEMA.equals(pal) && !"OTHER".equals(value)) {
                        codes.addAll(NotificationPreferenceCategory.catalogCodesOf(
                                NotificationPreferenceCategory.SISTEMA));
                    } else if (canonical != null) {
                        codes.add(canonical);
                    } else {
                        codes.addAll(NotificationPreferenceCategory.catalogCodesOf(value));
                    }
                });
        return codes;
    }

    private static LocalDate day(final String name, final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException exception) {
            throw ApiException.invalidNotificationFilter(name + " must be a date in yyyy-MM-dd format.", exception);
        }
    }
}
