package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A free-text term typed in the moderation tray search field, read the way the moderator
 * sees the screen.
 *
 * <p>The tray shows dates as {@code dd/MM HH:mm}. A term therefore matches a date or a time
 * as soon as it is <em>part</em> of how that instant reads: {@code 20/1}, {@code /10},
 * {@code 2026}, {@code 14:}, {@code :05}, {@code 20/10 14} and {@code 20 de oct} all find
 * a report filed on 20 October 2026 at 14:05. Whatever else is typed is compared as plain
 * text, case-insensitively, against the other columns of the tray.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ReportSearchTerm {

    /** Zone the tray renders instants with. */
    private static final ZoneId DISPLAY_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    /** Language of the month names the moderator reads in the tray. */
    private static final Locale SPANISH = Locale.forLanguageTag("es-AR");

    /** Spelling of September the tray does not use but a reader may type. */
    private static final String SEPTEMBER = "septiembre";

    /** Alternative spelling of September. */
    private static final String SETIEMBRE = "setiembre";

    /** Ways an instant reads: as the tray shows it, with the year, unpadded and with the month spelled out. */
    private static final List<DateTimeFormatter> READINGS = List.of(
            DateTimeFormatter.ofPattern("dd/MM HH:mm", SPANISH),
            DateTimeFormatter.ofPattern("d/M H:mm", SPANISH),
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", SPANISH),
            DateTimeFormatter.ofPattern("d/M/yyyy H:mm", SPANISH),
            DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy HH:mm", SPANISH));

    /** Runs of blanks, collapsed so {@code 20/10   14} still reads as {@code 20/10 14}. */
    private static final Pattern BLANKS = Pattern.compile("\s+");

    /** Term as typed, stripped; empty when the moderator typed nothing. */
    private final String raw;

    private ReportSearchTerm(final String term) {
        this.raw = term;
    }

    /**
     * Reads a term typed in the search field.
     *
     * @param term raw text of the field, possibly null or blank
     * @return the parsed term; a blank one lists the whole status, see {@link #isEmpty()}
     */
    public static ReportSearchTerm parse(final String term) {
        return new ReportSearchTerm(term == null ? "" : term.strip());
    }

    /**
     * @return the raw term as typed, stripped, or an empty string when blank
     */
    public String text() {
        return raw;
    }

    /**
     * @return true when nothing usable was typed, i.e. the tray lists without a filter
     */
    public boolean isEmpty() {
        return raw.isEmpty();
    }

    /**
     * @return the term folded to lower case for a case-insensitive text comparison
     */
    public String needle() {
        return raw.toLowerCase(Locale.ROOT);
    }

    /**
     * Tells whether the term is part of how an instant reads in the tray, whatever the piece
     * of the date or the time the moderator typed.
     *
     * @param instant instant of a report (filed or reviewed), possibly null
     * @return true when the term appears in any reading of that instant
     */
    public boolean matchesInstant(final Instant instant) {
        if (instant == null || isEmpty()) {
            return false;
        }
        final String dateNeedle = BLANKS.matcher(needle()).replaceAll(" ");
        final ZonedDateTime local = instant.atZone(DISPLAY_ZONE);
        for (final DateTimeFormatter reading : READINGS) {
            final String text = reading.format(local).toLowerCase(Locale.ROOT);
            if (text.contains(dateNeedle) || text.replace(SEPTEMBER, SETIEMBRE).contains(dateNeedle)) {
                return true;
            }
        }
        return false;
    }
}
