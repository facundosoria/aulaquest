package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Validates and normalizes the values of the settings keys the platform knows
 * about. Any other key is stored as received, so new configuration options do
 * not require changes here unless they need validation.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class CohortSettingsValidator {

    /** Settings key holding the display name shown instead of the course base name. */
    public static final String DISPLAY_NAME_KEY = "displayName";

    /** Legacy settings key for the description; mirrors the short one. */
    public static final String DESCRIPTION_KEY = "description";

    /** Settings key holding the short description shown in cohort cards. */
    public static final String SHORT_DESCRIPTION_KEY = "shortDescription";

    /** Settings key holding the long description shown in the cohort header. */
    public static final String LONG_DESCRIPTION_KEY = "longDescription";

    /** Settings key holding the hexadecimal color that identifies the cohort. */
    public static final String COLOR_KEY = "color";

    /** Settings key holding the modality of the cohort: PRESENTIAL, VIRTUAL or HYBRID. */
    public static final String MODALITY_KEY = "modality";

    /** Settings key holding the time the classes start, as HH:mm. */
    public static final String START_TIME_KEY = "startTime";

    /** Settings key holding the time the classes end, as HH:mm. */
    public static final String END_TIME_KEY = "endTime";

    /** Settings key holding the days of the week classes are held: MONDAY to SUNDAY. */
    public static final String CLASS_DAYS_KEY = "classDays";

    /** Settings key holding the classroom or meeting link. */
    public static final String CLASSROOM_KEY = "classroom";

    /** Settings key holding the tags of the cohort. */
    public static final String TAGS_KEY = "tags";

    /** Settings key holding the visibility of the cohort (PUBLIC or PRIVATE). */
    public static final String VISIBILITY_KEY = "visibility";

    /** Settings key holding the roadmap biomes enabled for the cohort; absent means all of them. */
    public static final String BIOMES_KEY = "biomes";

    /** Identifiers of the {@code Biome} enum of tpi-roadmap. */
    public static final Set<String> BIOME_IDS = Set.of("MEADOW", "DESERT", "SNOW", "LAVA", "SPACE", "JAPAN",
            "ZOMBIE", "CYBERPUNK", "CEMETERY", "PIRATE_ISLAND");

    /** Maximum length of the classroom. */
    public static final int CLASSROOM_MAX_LENGTH = 200;

    /** Maximum length of the display name. */
    public static final int DISPLAY_NAME_MAX_LENGTH = 100;

    /** Maximum length of the description. */
    public static final int DESCRIPTION_MAX_LENGTH = 500;

    /** Maximum short description length, also used by Course Base. */
    public static final int SHORT_DESCRIPTION_MAX_LENGTH = 150;

    /** Maximum long description length, also used by Course Base. */
    public static final int LONG_DESCRIPTION_MAX_LENGTH = 1500;

    /** Highest student limit a cohort may configure. */
    public static final int MAX_STUDENTS_LIMIT = 350;

    /** Most tags a cohort may have; the course import applies the same limit. */
    public static final int TAGS_MAX = 20;

    /** Longest tag. */
    public static final int TAG_MAX_LENGTH = 50;

    /** Longest text stored under a key this validator does not know. */
    public static final int UNKNOWN_TEXT_MAX_LENGTH = 2000;

    /** Most keys a settings document may hold. */
    public static final int MAX_KEYS = 60;

    /** Hexadecimal color such as #3A86FF. */
    private static final Pattern COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    /** Time of day such as 18:30. */
    private static final Pattern TIME_PATTERN = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d$");

    /** Modalities defined in the COHORT_MODALITY catalog. */
    private static final Set<String> MODALITIES = Set.of("PRESENTIAL", "VIRTUAL", "HYBRID");

    /** Visibilities defined for a cohort. */
    private static final Set<String> VISIBILITIES = Set.of("PUBLIC", "PRIVATE");

    private CohortSettingsValidator() {
    }

    /**
     * Returns the value to store for a settings key, trimming texts.
     * @param key settings key
     * @param value non-empty value received for the key
     * @return the normalized value
     * @throws ResponseStatusException with 400 when a known key has an invalid value
     */
    public static Object normalize(String key, Object value) {
        Object normalized = value instanceof String text ? text.trim() : value;
        return switch (key) {
            case DISPLAY_NAME_KEY -> text(key, normalized, DISPLAY_NAME_MAX_LENGTH);
            case DESCRIPTION_KEY -> text(key, normalized, DESCRIPTION_MAX_LENGTH);
            case SHORT_DESCRIPTION_KEY -> text(key, normalized, SHORT_DESCRIPTION_MAX_LENGTH);
            case LONG_DESCRIPTION_KEY -> text(key, normalized, LONG_DESCRIPTION_MAX_LENGTH);
            case COLOR_KEY -> matching(key, normalized, COLOR_PATTERN.asMatchPredicate()::test);
            case MODALITY_KEY -> matching(key, normalized, MODALITIES::contains);
            case VISIBILITY_KEY -> matching(key, normalized, VISIBILITIES::contains);
            case TAGS_KEY -> tags(key, normalized);
            case BIOMES_KEY -> biomes(key, normalized);
            case START_TIME_KEY, END_TIME_KEY -> matching(key, normalized, TIME_PATTERN.asMatchPredicate()::test);
            case CLASS_DAYS_KEY -> classDays(key, normalized);
            case CLASSROOM_KEY -> text(key, normalized, CLASSROOM_MAX_LENGTH);
            case CohortEnrollmentRules.ENROLLMENT_START_DATE_KEY,
                 CohortEnrollmentRules.ENROLLMENT_DEADLINE_KEY -> date(key, normalized);
            case CohortEnrollmentRules.MAX_STUDENTS_KEY -> maxStudents(normalized);
            case CohortInvitationRules.LINK_TTL_HOURS_KEY -> boundedInteger(key, normalized,
                    CohortInvitationRules.MIN_LINK_TTL_HOURS, CohortInvitationRules.MAX_LINK_TTL_HOURS);
            case CohortInvitationRules.REGISTRATION_ALERT_DAYS_KEY -> boundedInteger(key, normalized,
                    CohortInvitationRules.MIN_REGISTRATION_ALERT_DAYS,
                    CohortInvitationRules.MAX_REGISTRATION_ALERT_DAYS);
            default -> unknown(key, normalized);
        };
    }

    /**
     * Checks the rules that involve more than one key of the final settings document: how many
     * keys it holds and that the classes end after they start. Only the rules the change touches
     * are checked, so a cohort stored before a rule existed can still edit its other settings: a
     * document already over {@link #MAX_KEYS} is refused only when the change makes it grow.
     * @param settings settings about to be stored
     * @param changedKeys keys the request sets or removes
     * @param previousKeyCount keys the stored document held before the change (0 on creation)
     * @throws ResponseStatusException with 400 when a rule is broken
     */
    public static void validateDocument(Map<String, Object> settings, Set<String> changedKeys,
                                        int previousKeyCount) {
        if (settings == null || changedKeys == null || changedKeys.isEmpty()) {
            return;
        }
        if (settings.size() > MAX_KEYS && settings.size() > previousKeyCount) {
            throw invalid("settings may hold at most " + MAX_KEYS + " keys");
        }
        boolean scheduleChanged = changedKeys.contains(START_TIME_KEY) || changedKeys.contains(END_TIME_KEY);
        if (scheduleChanged
                && settings.get(START_TIME_KEY) instanceof String start && settings.get(END_TIME_KEY) instanceof String end
                && TIME_PATTERN.matcher(start).matches() && TIME_PATTERN.matcher(end).matches()
                && end.compareTo(start) <= 0) {
            throw invalid(END_TIME_KEY + " must be after " + START_TIME_KEY);
        }
    }

    /**
     * Keys this validator does not know are stored as received, so new options need no change
     * here, but a text cannot grow without limit.
     * @param key settings key
     * @param value normalized value
     * @return the value to store
     */
    private static Object unknown(String key, Object value) {
        if (value instanceof String text && text.length() > UNKNOWN_TEXT_MAX_LENGTH) {
            throw invalid(key + " must be a text of at most " + UNKNOWN_TEXT_MAX_LENGTH + " characters");
        }
        return value;
    }

    private static String text(String key, Object value, int maxLength) {
        if (!(value instanceof String text) || text.length() > maxLength) {
            throw invalid(key + " must be a text of at most " + maxLength + " characters");
        }
        return text;
    }

    private static String matching(String key, Object value, Predicate<String> rule) {
        if (!(value instanceof String text) || !rule.test(text)) {
            throw invalid(key + " has an invalid value");
        }
        return text;
    }

    private static String date(String key, Object value) {
        if (value instanceof String text) {
            try {
                return LocalDate.parse(text).toString();
            } catch (DateTimeParseException e) {
                throw invalid(key + " must be a valid date", e);
            }
        }
        throw invalid(key + " must be a valid date");
    }

    private static Integer maxStudents(Object value) {
        if (value instanceof Integer number && number >= 1 && number <= MAX_STUDENTS_LIMIT) {
            return number;
        }
        throw invalid(CohortEnrollmentRules.MAX_STUDENTS_KEY
                + " must be an integer between 1 and " + MAX_STUDENTS_LIMIT);
    }

    private static Integer boundedInteger(String key, Object value, int min, int max) {
        if (value instanceof Integer number && number >= min && number <= max) {
            return number;
        }
        throw invalid(key + " must be an integer between " + min + " and " + max);
    }

    private static Object tags(String key, Object value) {
        List<String> tags;
        if (value instanceof List<?> list) {
            tags = list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
        } else if (value instanceof String text) {
            tags = Arrays.stream(text.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
        } else {
            throw invalid(key + " must be a list of tags or a comma-separated text");
        }
        if (tags.size() > TAGS_MAX) {
            throw invalid(key + " may hold at most " + TAGS_MAX + " tags");
        }
        if (tags.stream().anyMatch(tag -> tag.length() > TAG_MAX_LENGTH)) {
            throw invalid(key + " entries must have at most " + TAG_MAX_LENGTH + " characters");
        }
        return tags;
    }

    private static List<String> biomes(String key, Object value) {
        if (!(value instanceof List<?> items) || items.isEmpty()) {
            throw invalid(key + " must be a non-empty list of biomes");
        }
        List<String> biomes = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof String text) || !BIOME_IDS.contains(text)) {
                throw invalid(key + " contains an invalid biome: " + item);
            }
            if (biomes.contains(text)) {
                throw invalid(key + " must not contain duplicate biomes: " + text);
            }
            biomes.add(text);
        }
        return Collections.unmodifiableList(biomes);
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private static List<String> classDays(String key, Object value) {
        List<?> items;
        if (value instanceof List<?> list) {
            items = list;
        } else if (value instanceof String text) {
            items = text.isBlank() ? List.of() : Arrays.asList(text.split(","));
        } else {
            throw invalid(key + " must be a list of ISO days of the week");
        }
        List<String> days = new ArrayList<>();
        Set<DayOfWeek> seen = new HashSet<>();
        for (Object item : items) {
            if (item == null) {
                throw invalid(key + " must not contain null elements");
            }
            if (!(item instanceof String text)) {
                throw invalid(key + " elements must be strings");
            }
            String dayName = text.trim().toUpperCase(Locale.ROOT);
            if (dayName.isBlank()) {
                continue;
            }
            DayOfWeek day;
            try {
                day = DayOfWeek.valueOf(dayName);
            } catch (IllegalArgumentException e) {
                throw invalid(key + " contains an invalid day of week: " + dayName, e);
            }
            if (!seen.add(day)) {
                throw invalid(key + " must not contain duplicate days: " + dayName);
            }
            days.add(day.name());
        }
        return Collections.unmodifiableList(days);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException invalid(String message, Throwable cause) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message, cause);
    }
}
