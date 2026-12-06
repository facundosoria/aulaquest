package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.springframework.http.HttpStatus;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;

/**
 * Orders of the participants list. Names and logins live in users-service, so
 * the orders a person picks are applied in memory once the participants carry them.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CohortParticipantSort {

    /** Students first, then the teaching staff, each by last name and first name. */
    NAME,

    /** Most recent login first. */
    NEWEST_CONNECTION,

    /** Oldest login first. */
    OLDEST_CONNECTION,

    /**
     * The order when the caller asks for none: the database orders and paginates, and
     * Users is asked only about the page. It is the cheap order for the screens that read
     * every page and order the list themselves, and it is what they got before the other
     * orders existed. Not accepted as a value of the parameter.
     */
    STORED;

    /** Language whose alphabet orders the names. */
    private static final Locale NAMES_LOCALE = Locale.forLanguageTag("es");

    /**
     * Whether the database can apply this order. When it cannot, the order needs the
     * names or logins of users-service and the whole filtered cohort is ordered in memory.
     *
     * @return true when the database orders and paginates
     */
    public boolean inDatabase() {
        return this == STORED;
    }

    /**
     * Reads the order sent by the caller.
     *
     * @param raw value of the sort parameter
     * @return the order, {@link #STORED} when none was sent
     */
    public static CohortParticipantSort from(String raw) {
        if (raw == null || raw.isBlank()) {
            return STORED;
        }
        String clean = raw.trim().toUpperCase(Locale.ROOT);
        try {
            CohortParticipantSort sort = valueOf(clean);
            if (sort != STORED) {
                return sort;
            }
        } catch (IllegalArgumentException unknown) {
            throw unknownSort(raw, unknown);
        }
        throw unknownSort(raw, null);
    }

    private static CourseException unknownSort(String raw, Throwable cause) {
        return new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.VALIDATION_ERROR,
                Map.of(), "Unknown participant sort: " + raw.trim(), cause);
    }

    /**
     * Builds the comparator of this order. People without the value it orders
     * by go last, and ties keep the order of the list being sorted.
     *
     * @return comparator of participants
     */
    public Comparator<CohortParticipantDto> comparator() {
        Comparator<CohortParticipantDto> byName = byName();
        return switch (this) {
            case NAME -> Comparator.comparing(CohortParticipantSort::roleName,
                    Comparator.nullsLast(Comparator.<String>reverseOrder())).thenComparing(byName);
            case NEWEST_CONNECTION -> Comparator.comparing(CohortParticipantDto::getLastConnectionDatetime,
                    Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(byName);
            case OLDEST_CONNECTION -> Comparator.comparing(CohortParticipantDto::getLastConnectionDatetime,
                    Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(byName);
            // Applied by the database; kept consistent should it ever be ordered here.
            case STORED -> Comparator.comparing(CohortParticipantSort::roleName,
                    Comparator.nullsLast(Comparator.<String>reverseOrder()));
        };
    }

    private static Comparator<CohortParticipantDto> byName() {
        // Accents and case do not order: "alvarez" and "Álvarez" are the same name.
        Collator collator = Collator.getInstance(NAMES_LOCALE);
        collator.setStrength(Collator.PRIMARY);
        Comparator<String> names = Comparator.nullsLast(collator::compare);
        return Comparator.comparing(CohortParticipantSort::lastName, names)
                .thenComparing(CohortParticipantSort::firstName, names);
    }

    private static String roleName(CohortParticipantDto participant) {
        return participant.getRole() == null ? null : participant.getRole().name();
    }

    private static String lastName(CohortParticipantDto participant) {
        // Users may answer only the composed name: it orders the person then.
        String lastName = blankToNull(participant.getLastName());
        return lastName != null ? lastName : blankToNull(participant.getFullName());
    }

    private static String firstName(CohortParticipantDto participant) {
        return blankToNull(participant.getFirstName());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
