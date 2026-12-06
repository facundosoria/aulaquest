package com.utn.socialnotifications.notifications.filter;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.model.NotificationSearchText;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits the search box text into {@link SearchTerm}s.
 *
 * <p>Words and numbers are matched as substrings, accent- and case-insensitively. A term written
 * as a date ({@code 15/10/2026}, {@code 15/10}, {@code 15-10-2026} or {@code 2026-10-15}) also
 * matches the notifications created on that day, and the date as it appears in bodies
 * ({@code dd/MM/yyyy}). A day and month without a year means the latest such day not in the future.
 */
@SuppressWarnings("PMD.CommentSize")
public class SearchTermParser {

    /** Longest accepted search text. */
    public static final int MAX_QUERY_LENGTH = 100;

    /** Most terms in one search. */
    public static final int MAX_TERMS = 8;

    /** Day first: {@code 15/10}, {@code 15/10/2026}, {@code 15-10-2026}. */
    private static final Pattern DAY_FIRST = Pattern.compile(
            "^(?<day>\\d{1,2})[/-](?<month>\\d{1,2})(?:[/-](?<year>\\d{4}))?$");

    /** ISO: {@code 2026-10-15}. */
    private static final Pattern ISO = Pattern.compile("^(?<year>\\d{4})-(?<month>\\d{1,2})-(?<day>\\d{1,2})$");

    /** Regex group of the day. */
    private static final String DAY_GROUP = "day";

    /** Regex group of the month. */
    private static final String MONTH_GROUP = "month";

    /** Regex group of the year. */
    private static final String YEAR_GROUP = "year";

    /** How bodies print a full date. */
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** How bodies print a day and month. */
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM");

    /** Zone of the calendar days. */
    private final ZoneId timeZone;

    /** Clock used to pick the year of a date without one. */
    private final Clock clock;

    /**
     * Creates the parser.
     *
     * @param zone zone of the calendar days.
     * @param referenceClock clock used to resolve dates without a year.
     */
    public SearchTermParser(final ZoneId zone, final Clock referenceClock) {
        this.timeZone = zone;
        this.clock = referenceClock;
    }

    /**
     * Parses the search text.
     *
     * @param query raw search text, may be {@code null}.
     * @return the terms; empty when the text is blank.
     */
    public List<SearchTerm> parse(final String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        if (query.length() > MAX_QUERY_LENGTH) {
            throw ApiException.invalidNotificationFilter("q must be at most " + MAX_QUERY_LENGTH + " characters.");
        }
        Set<String> words = new LinkedHashSet<>(List.of(NotificationSearchText.normalize(query).split(" ")));
        words.remove("");
        if (words.size() > MAX_TERMS) {
            throw ApiException.invalidNotificationFilter("q must have at most " + MAX_TERMS + " words.");
        }
        List<SearchTerm> terms = new ArrayList<>();
        for (String word : words) {
            terms.add(date(word).map(day -> dateTerm(word, day)).orElseGet(() -> SearchTerm.text(word)));
        }
        return terms;
    }

    private SearchTerm dateTerm(final String word, final ParsedDay parsed) {
        Set<String> fragments = new LinkedHashSet<>();
        fragments.add(word);
        fragments.add(parsed.day().format(parsed.withYear() ? FULL : DAY_MONTH));
        return new SearchTerm(new ArrayList<>(fragments), parsed.day().atStartOfDay(timeZone).toInstant(),
                parsed.day().plusDays(1).atStartOfDay(timeZone).toInstant());
    }

    private Optional<ParsedDay> date(final String word) {
        Matcher iso = ISO.matcher(word);
        if (iso.matches()) {
            return day(number(iso, YEAR_GROUP), number(iso, MONTH_GROUP), number(iso, DAY_GROUP))
                    .map(day -> new ParsedDay(day, true));
        }
        Matcher dayFirst = DAY_FIRST.matcher(word);
        if (!dayFirst.matches()) {
            return Optional.empty();
        }
        int dayOfMonth = number(dayFirst, DAY_GROUP);
        int month = number(dayFirst, MONTH_GROUP);
        if (dayFirst.group(YEAR_GROUP) != null) {
            return day(number(dayFirst, YEAR_GROUP), month, dayOfMonth).map(day -> new ParsedDay(day, true));
        }
        LocalDate today = LocalDate.now(clock.withZone(timeZone));
        return day(today.getYear(), month, dayOfMonth)
                .map(day -> day.isAfter(today) ? day.minusYears(1) : day)
                .map(day -> new ParsedDay(day, false));
    }

    private static int number(final Matcher matcher, final String group) {
        return Integer.parseInt(matcher.group(group));
    }

    private static Optional<LocalDate> day(final int year, final int month, final int dayOfMonth) {
        try {
            return Optional.of(LocalDate.of(year, month, dayOfMonth));
        } catch (DateTimeException invalid) {
            return Optional.empty();
        }
    }

    /**
     * A date read from a term.
     *
     * @param day the calendar day.
     * @param withYear whether the term spelled the year.
     */
    private record ParsedDay(LocalDate day, boolean withYear) {
    }
}
