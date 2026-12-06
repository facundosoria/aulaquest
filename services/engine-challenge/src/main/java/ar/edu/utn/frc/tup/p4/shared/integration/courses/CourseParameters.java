package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseParameterResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable, validated COURSE parameter snapshot resolved by Courses.
 *
 * <p>Global snapshots have a null {@code configurationRevision}. Cohort-effective snapshots
 * require a nonnegative revision. All other components are mandatory.
 *
 * @param xpByDifficulty standard challenge XP
 * @param personalizedXpByComplexity personalized challenge XP
 * @param qualityVariationPercent quality and time variation
 * @param aiBonusPenaltyPercent AI adjustment
 * @param maxRetries retry ceiling
 * @param coinsByRequirement default challenge coins by mandatory/optional requirement
 * @param versions global parameter revisions
 * @param configurationRevision cohort configuration revision, null for global snapshots
 * @param optionalValues optional {@code t03.} cohort values Courses returned, never required
 * @param optionalVersions global versions of the optional values
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseParameters(
        Map<String, Integer> xpByDifficulty,
        Map<String, Integer> personalizedXpByComplexity,
        int qualityVariationPercent,
        int aiBonusPenaltyPercent,
        int maxRetries,
        Map<String, Integer> coinsByRequirement,
        Map<String, Integer> versions,
        Long configurationRevision,
        Map<String, Object> optionalValues,
        Map<String, Integer> optionalVersions) {

    /** Shared validation suffix for integer-valued parameters. */
    private static final String MUST_BE_INTEGER = " must be an integer";

    /** PAR-01: base XP per difficulty. */
    public static final String PAR_01 = "PAR-01";
    /** PAR-02: XP for personalized challenges per complexity. */
    public static final String PAR_02 = "PAR-02";
    /** PAR-03: default coins per challenge requirement. */
    public static final String PAR_03 = "PAR-03";
    /** PAR-04: quality and resolution-time variation. */
    public static final String PAR_04 = "PAR-04";
    /** PAR-05: AI usage bonus or penalty. */
    public static final String PAR_05 = "PAR-05";
    /** PAR-13: maximum configurable retries. */
    public static final String PAR_13 = "PAR-13";

    /** Easy difficulty key. */
    public static final String DIFFICULTY_EASY = "easy";
    /** Medium difficulty key. */
    public static final String DIFFICULTY_MEDIUM = "medium";
    /** Hard difficulty key. */
    public static final String DIFFICULTY_HARD = "hard";
    /** Low personalized challenge complexity. */
    public static final String COMPLEXITY_LOW = "low";
    /** Medium personalized challenge complexity. */
    public static final String COMPLEXITY_MEDIUM = "medium";
    /** High personalized challenge complexity. */
    public static final String COMPLEXITY_HIGH = "high";
    /** Mandatory challenge requirement key. */
    public static final String REQUIREMENT_MANDATORY = "mandatory";
    /** Optional challenge requirement key. */
    public static final String REQUIREMENT_OPTIONAL = "optional";

    /** Consumed keys in deterministic read order. */
    public static final List<String> EFFECTIVE_KEYS =
            List.of(PAR_01, PAR_02, PAR_03, PAR_04, PAR_05, PAR_13);
    /** Engine-declared COURSE keys read when present; their absence never fails a read. */
    public static final List<String> OPTIONAL_KEYS = ParameterCatalog.XP_PENALTY_KEYS;
    /** Complete set of consumed keys. */
    public static final Set<String> REQUIRED_KEYS = Set.copyOf(EFFECTIVE_KEYS);

    /** Difficulty keys published by PAR-01 that every configuration must contain. */
    public static final Set<String> BASE_DIFFICULTIES =
            Set.of(DIFFICULTY_EASY, DIFFICULTY_MEDIUM, DIFFICULTY_HARD);
    /** Complexity keys published by PAR-02. */
    private static final Set<String> COMPLEXITIES =
            Set.of(COMPLEXITY_LOW, COMPLEXITY_MEDIUM, COMPLEXITY_HIGH);
    /** Requirement keys published by PAR-03. */
    private static final Set<String> REQUIREMENTS =
            Set.of(REQUIREMENT_MANDATORY, REQUIREMENT_OPTIONAL);
    /** Maximum allowed percentage. */
    private static final int MAX_PERCENTAGE = 100;

    /** Copies and validates every component. */
    public CourseParameters {
        xpByDifficulty = checkedMapWithRequired(xpByDifficulty, BASE_DIFFICULTIES, "xpByDifficulty", 0);
        personalizedXpByComplexity =
                checkedMap(personalizedXpByComplexity, COMPLEXITIES, "personalizedXpByComplexity", 0);
        coinsByRequirement = checkedMap(coinsByRequirement, REQUIREMENTS, "coinsByRequirement", 0);
        versions = checkedMap(versions, REQUIRED_KEYS, "versions", 1);
        if (qualityVariationPercent < 0 || qualityVariationPercent > MAX_PERCENTAGE) {
            throw unavailable("qualityVariationPercent must be between 0 and " + MAX_PERCENTAGE);
        }
        if (aiBonusPenaltyPercent < 0 || aiBonusPenaltyPercent > MAX_PERCENTAGE) {
            throw unavailable("aiBonusPenaltyPercent must be between 0 and " + MAX_PERCENTAGE);
        }
        if (maxRetries <= 0) {
            throw unavailable("maxRetries must be positive");
        }
        if (configurationRevision != null && configurationRevision < 0) {
            throw unavailable("configurationRevision must not be negative");
        }
        optionalValues = optionalValues == null ? Map.of() : Map.copyOf(optionalValues);
        optionalVersions = optionalVersions == null ? Map.of() : Map.copyOf(optionalVersions);
    }


    /**
     * Parses and validates the global Courses catalog.
     *
     * @param responses global parameter array
     * @return validated global snapshot
     */
    public static CourseParameters fromGlobal(List<CourseParameterResponse> responses) {
        if (responses == null) {
            throw unavailable("Courses returned no global parameter catalog");
        }
        Map<String, Object> values = new HashMap<>();
        Map<String, Integer> parameterVersions = new HashMap<>();
        for (CourseParameterResponse response : responses) {
            if (response == null || response.key() == null || !REQUIRED_KEYS.contains(response.key())) {
                continue;
            }
            if (response.value() == null || response.version() == null || response.version() < 1) {
                throw unavailable("Courses returned an invalid global value for " + response.key());
            }
            if (values.containsKey(response.key())) {
                throw unavailable("Courses returned duplicate global parameter " + response.key());
            }
            values.put(response.key(), response.value());
            parameterVersions.put(response.key(), response.version());
        }
        requireComplete(values, parameterVersions);
        return build(values, parameterVersions, null);
    }

    /**
     * Validates a complete cohort configuration without resolving overrides locally.
     *
     * @param response effective configuration from Courses
     * @param courseCohortId requested cohort
     * @return validated cohort snapshot
     */
    public static CourseParameters fromConfiguration(
            CourseConfigurationResponse response, UUID courseCohortId) {
        if (response == null || courseCohortId == null
                || !courseCohortId.equals(response.courseCohortId())) {
            throw unavailable("Courses returned the wrong configuration cohort");
        }
        if (response.revision() == null || response.revision() < 0) {
            throw unavailable("Courses returned an invalid configuration revision");
        }
        if (response.parameters() == null) {
            throw unavailable("Courses returned no effective parameters");
        }
        Map<String, Object> values = new HashMap<>();
        Map<String, Integer> parameterVersions = new HashMap<>();
        for (String key : EFFECTIVE_KEYS) {
            CourseConfigurationResponse.ParameterValue parameter = response.parameters().get(key);
            if (parameter == null || parameter.value() == null
                    || parameter.globalVersion() == null || parameter.globalVersion() < 1) {
                throw unavailable("Courses returned an invalid effective value for " + key);
            }
            values.put(key, parameter.value());
            parameterVersions.put(key, parameter.globalVersion());
        }
        Map<String, Object> optional = new HashMap<>();
        Map<String, Integer> optionalVersionsRead = new HashMap<>();
        for (String key : OPTIONAL_KEYS) {
            CourseConfigurationResponse.ParameterValue parameter = response.parameters().get(key);
            // An optional value Courses cannot describe is left out; its consumer decides what absence means.
            if (parameter != null && parameter.value() != null
                    && parameter.globalVersion() != null && parameter.globalVersion() >= 1) {
                optional.put(key, parameter.value());
                optionalVersionsRead.put(key, parameter.globalVersion());
            }
        }
        CourseParameters required = build(values, parameterVersions, response.revision());
        return new CourseParameters(required.xpByDifficulty(), required.personalizedXpByComplexity(),
                required.qualityVariationPercent(), required.aiBonusPenaltyPercent(), required.maxRetries(),
                required.coinsByRequirement(), required.versions(), required.configurationRevision(),
                optional, optionalVersionsRead);
    }

    private static CourseParameters build(
            Map<String, Object> values,
            Map<String, Integer> parameterVersions,
            Long configurationRevision) {
        return new CourseParameters(
                requiredIntegerMapWithRequired(values.get(PAR_01), BASE_DIFFICULTIES, PAR_01),
                requiredIntegerMap(values.get(PAR_02), COMPLEXITIES, PAR_02),
                percentage(values.get(PAR_04), PAR_04),
                percentage(values.get(PAR_05), PAR_05),
                positiveInteger(values.get(PAR_13), PAR_13),
                requiredIntegerMap(values.get(PAR_03), REQUIREMENTS, PAR_03),
                Map.copyOf(parameterVersions),
                configurationRevision, null, null);
    }

    private static void requireComplete(Map<String, Object> values, Map<String, Integer> parameterVersions) {
        for (String key : EFFECTIVE_KEYS) {
            if (!values.containsKey(key) || !parameterVersions.containsKey(key)) {
                throw unavailable("Courses did not return required parameter " + key);
            }
        }
    }

    private static Map<String, Integer> requiredIntegerMapWithRequired(
            Object value,
            Set<String> required,
            String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw unavailable(label + " must be a JSON object");
        }
        for (String req : required) {
            if (!raw.containsKey(req)) {
                throw unavailable(label + "." + req + MUST_BE_INTEGER);
            }
        }
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key) || key.isBlank()) {
                throw unavailable(label + " contains an invalid key");
            }
            if (!(entry.getValue() instanceof Number number)) {
                throw unavailable(label + "." + key + MUST_BE_INTEGER);
            }
            int parsed = integer(number, label + "." + key);
            if (parsed < 0) {
                throw unavailable(label + "." + key + " must not be negative");
            }
            result.put(key, parsed);
        }
        return checkedMapWithRequired(result, required, label, 0);
    }

    private static Map<String, Integer> checkedMapWithRequired(
            Map<String, Integer> source,
            Set<String> required,
            String label,
            int minimum) {
        if (source == null || !source.keySet().containsAll(required)) {
            throw unavailable(label + " must contain at least " + required);
        }
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                throw unavailable(label + " contains a blank key");
            }
            Integer value = entry.getValue();
            if (value == null || value < minimum) {
                throw unavailable(label + "." + key + " must be at least " + minimum);
            }
            result.put(key, value);
        }
        return Map.copyOf(result);
    }

    private static Map<String, Integer> requiredIntegerMap(
            Object value,
            Set<String> required,
            String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw unavailable(label + " must be a JSON object");
        }
        Map<String, Integer> result = new HashMap<>();
        for (String key : required) {
            if (!(raw.get(key) instanceof Number number)) {
                throw unavailable(label + "." + key + MUST_BE_INTEGER);
            }
            int parsed = integer(number, label + "." + key);
            if (parsed < 0) {
                throw unavailable(label + "." + key + " must not be negative");
            }
            result.put(key, parsed);
        }
        return checkedMap(result, required, label, 0);
    }

    private static Map<String, Integer> checkedMap(
            Map<String, Integer> source,
            Set<String> required,
            String label,
            int minimum) {
        if (source == null || !source.keySet().equals(required)) {
            throw unavailable(label + " must contain exactly " + required);
        }
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            Integer value = entry.getValue();
            if (value == null || value < minimum) {
                throw unavailable(label + "." + entry.getKey() + " must be at least " + minimum);
            }
            result.put(entry.getKey(), value);
        }
        return Map.copyOf(result);
    }

    private static int percentage(Object value, String label) {
        int parsed = integerValue(value, label);
        if (parsed < 0 || parsed > MAX_PERCENTAGE) {
            throw unavailable(label + " must be between 0 and " + MAX_PERCENTAGE);
        }
        return parsed;
    }

    private static int positiveInteger(Object value, String label) {
        int parsed = integerValue(value, label);
        if (parsed <= 0) {
            throw unavailable(label + " must be positive");
        }
        return parsed;
    }

    private static int integerValue(Object value, String label) {
        if (!(value instanceof Number number)) {
            throw unavailable(label + MUST_BE_INTEGER);
        }
        return integer(number, label);
    }

    private static int integer(Number number, String label) {
        if (number.doubleValue() != number.intValue()) {
            throw unavailable(label + MUST_BE_INTEGER);
        }
        return number.intValue();
    }

    private static CourseServiceUnavailableException unavailable(String message) {
        return new CourseServiceUnavailableException(new IllegalArgumentException(message));
    }

}
