package ar.edu.utn.frc.tup.p4.shared.domain.model;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reward parameters frozen when an attempt is opened.
 *
 * @param xpByDifficulty standard challenge XP by difficulty
 * @param personalizedXpByComplexity personalized challenge XP by complexity
 * @param qualityVariationPercent quality and resolution-time variation
 * @param aiBonusPenaltyPercent AI adjustment
 * @param versions global version of every consumed Courses parameter
 * @param coinsByRequirement base coins for mandatory and optional challenges
 * @param maxRetries PAR-13 ceiling observed for the attempt
 * @param configurationRevision cohort configuration revision observed for the attempt
 * @param optionalVersions global versions of the optional cohort values read, empty on old snapshots
 * @param xpPenalty retry XP penalty policy, disabled on old snapshots
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptRewardParametersSnapshot(
        @JsonProperty(value = "xpByDifficulty", required = true)
        Map<String, Integer> xpByDifficulty,
        @JsonProperty(value = "personalizedXpByComplexity", required = true)
        Map<String, Integer> personalizedXpByComplexity,
        @JsonProperty(value = "qualityVariationPercent", required = true)
        int qualityVariationPercent,
        @JsonProperty(value = "aiBonusPenaltyPercent", required = true)
        int aiBonusPenaltyPercent,
        @JsonProperty(value = "versions", required = true)
        Map<String, Integer> versions,
        @JsonProperty(value = "coinsByRequirement", required = true)
        Map<String, Integer> coinsByRequirement,
        @JsonProperty(value = "maxRetries", required = true)
        int maxRetries,
        @JsonProperty(value = "configurationRevision", required = true)
        Long configurationRevision,
        @JsonProperty("optionalVersions")
        Map<String, Integer> optionalVersions,
        @JsonProperty("xpPenalty")
        XpPenaltySettings xpPenalty) {

    /** Difficulty keys published by PAR-01 that must always be present. */
    private static final Set<String> BASE_DIFFICULTIES = CourseParameters.BASE_DIFFICULTIES;
    /** Complexity keys published by PAR-02. */
    private static final Set<String> COMPLEXITIES =
            Set.of(CourseParameters.COMPLEXITY_LOW, CourseParameters.COMPLEXITY_MEDIUM,
                    CourseParameters.COMPLEXITY_HIGH);
    /** Requirement keys published by PAR-03. */
    private static final Set<String> REQUIREMENTS =
            Set.of(CourseParameters.REQUIREMENT_MANDATORY, CourseParameters.REQUIREMENT_OPTIONAL);
    /** Largest accepted percentage. */
    private static final int MAX_PERCENTAGE = 100;

    /** Validates every frozen value before it can be serialized or persisted.
     * An absent configuration revision is never interpreted as the valid revision zero.
     */
    @JsonCreator
    public AttemptRewardParametersSnapshot {
        xpByDifficulty = validatedMapWithRequired(xpByDifficulty, BASE_DIFFICULTIES, "xpByDifficulty", 0);
        personalizedXpByComplexity = validatedMap(
                personalizedXpByComplexity, COMPLEXITIES, "personalizedXpByComplexity", 0);
        versions = validatedMap(versions, CourseParameters.REQUIRED_KEYS, "versions", 1);
        coinsByRequirement = validatedMap(coinsByRequirement, REQUIREMENTS, "coinsByRequirement", 0);
        percentage(qualityVariationPercent, "qualityVariationPercent");
        percentage(aiBonusPenaltyPercent, "aiBonusPenaltyPercent");
        if (maxRetries <= 0) {
            throw new IllegalArgumentException("maxRetries must be positive, came " + maxRetries);
        }
        if (configurationRevision == null) {
            throw new IllegalArgumentException("configurationRevision is required");
        }
        if (configurationRevision < 0) {
            throw new IllegalArgumentException(
                    "configurationRevision must not be negative, came " + configurationRevision);
        }
        optionalVersions = optionalVersions == null ? Map.of() : Map.copyOf(optionalVersions);
        xpPenalty = xpPenalty == null ? XpPenaltySettings.disabled() : xpPenalty;
    }


    /**
     * Builds the immutable attempt snapshot from the cohort-effective Courses values.
     *
     * @param parameters effective cohort parameters
     * @return validated snapshot
     */
    public static AttemptRewardParametersSnapshot from(CourseParameters parameters) {
        return from(parameters, XpPenaltySettings.disabled());
    }

    /**
     * Builds the immutable attempt snapshot with the resolved retry penalty policy.
     *
     * @param parameters effective cohort parameters
     * @param xpPenalty resolved retry penalty policy
     * @return validated snapshot
     */
    public static AttemptRewardParametersSnapshot from(CourseParameters parameters, XpPenaltySettings xpPenalty) {
        Objects.requireNonNull(parameters, "parameters");
        return new AttemptRewardParametersSnapshot(
                parameters.xpByDifficulty(),
                parameters.personalizedXpByComplexity(),
                parameters.qualityVariationPercent(),
                parameters.aiBonusPenaltyPercent(),
                parameters.versions(),
                parameters.coinsByRequirement(),
                parameters.maxRetries(),
                Objects.requireNonNull(parameters.configurationRevision(), "configurationRevision is required"),
                parameters.optionalVersions(),
                xpPenalty);
    }

    /**
     * Returns the frozen default coin amount for the challenge requirement.
     *
     * @param mandatory whether the challenge is mandatory
     * @return frozen base coins
     */
    public int coinsFor(boolean mandatory) {
        String requirement = mandatory
                ? CourseParameters.REQUIREMENT_MANDATORY
                : CourseParameters.REQUIREMENT_OPTIONAL;
        Integer coins = coinsByRequirement.get(requirement);
        if (coins == null) {
            throw new IllegalStateException("Missing coin amount for the challenge requirement");
        }
        return coins;
    }

    /**
     * Returns standard challenge XP for the pinned difficulty key.
     *
     * @param difficulty difficulty key
     * @return frozen XP
     */
    public int xpFor(String difficulty) {
        Integer xp = xpByDifficulty.get(difficulty);
        if (xp == null) {
            throw new IllegalArgumentException("Unknown difficulty key: " + difficulty);
        }
        return xp;
    }

    /**
     * Whether this snapshot contains a configured base XP amount for the difficulty key.
     *
     * @param difficulty difficulty key
     * @return true when the difficulty is recognized
     */
    public boolean hasDifficulty(String difficulty) {
        return difficulty != null && xpByDifficulty.containsKey(difficulty);
    }

    private static Map<String, Integer> validatedMapWithRequired(
            Map<String, Integer> source, Set<String> required, String name, int minimum) {
        if (source == null || !source.keySet().containsAll(required)) {
            throw new IllegalArgumentException(name + " must contain at least " + required);
        }
        Map<String, Integer> copy = new HashMap<>();
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            Integer value = entry.getValue();
            if (value == null || value < minimum) {
                throw new IllegalArgumentException(
                        name + " contains an invalid value for " + entry.getKey());
            }
            copy.put(entry.getKey(), value);
        }
        return Map.copyOf(copy);
    }

    private static Map<String, Integer> validatedMap(
            Map<String, Integer> source, Set<String> expected, String name, int minimum) {
        if (source == null || !source.keySet().equals(expected)) {
            throw new IllegalArgumentException(name + " must contain exactly " + expected);
        }
        Map<String, Integer> copy = new HashMap<>();
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            Integer value = entry.getValue();
            if (value == null || value < minimum) {
                throw new IllegalArgumentException(
                        name + " contains an invalid value for " + entry.getKey());
            }
            copy.put(entry.getKey(), value);
        }
        return Map.copyOf(copy);
    }

    private static void percentage(int value, String name) {
        if (value < 0 || value > MAX_PERCENTAGE) {
            throw new IllegalArgumentException(name + " must be between 0 and 100, came " + value);
        }
    }
}
