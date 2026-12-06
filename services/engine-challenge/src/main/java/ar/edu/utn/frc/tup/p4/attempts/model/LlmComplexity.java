package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;

import java.util.Locale;

/** Complexity bands for LLM challenges. */
@SuppressWarnings("PMD.CommentSize")
public enum LlmComplexity {

    /** Low complexity LLM challenge band. */
    LOW(CourseParameters.COMPLEXITY_LOW),

    /** Medium complexity LLM challenge band. */
    MEDIUM(CourseParameters.COMPLEXITY_MEDIUM),

    /** High complexity LLM challenge band. */
    HIGH(CourseParameters.COMPLEXITY_HIGH);

    /** Courses PAR-02 map key associated with this complexity. */
    private final String complexityKey;

    LlmComplexity(String mapKey) {
        this.complexityKey = mapKey;
    }

    /**
     * Returns the string key used in the reward snapshot map.
     *
     * @return complexity key
     */
    public String key() {
        return complexityKey;
    }

    /**
     * Resolves an {@link LlmComplexity} constant from its name or key.
     *
     * @param value string complexity name or key
     * @return matched complexity or {@code null}
     */
    public static LlmComplexity fromString(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (LlmComplexity complexity : values()) {
            if (complexity.complexityKey.equalsIgnoreCase(normalized)
                    || complexity.name().equalsIgnoreCase(normalized)) {
                return complexity;
            }
        }
        return null;
    }

    /**
     * Automatically infers a stub complexity from an academic challenge difficulty.
     *
     * @param difficulty academic difficulty
     * @return inferred complexity
     */
    public static LlmComplexity fromDifficulty(ChallengeDifficulty difficulty) {
        if (difficulty == null) {
            return MEDIUM;
        }
        return switch (difficulty) {
            case BASIC -> LOW;
            case MEDIUM -> MEDIUM;
            case ADVANCED -> HIGH;
        };
    }

    /**
     * Resolves the effective complexity by prioritizing the external value from T07,
     * falling back to the academic difficulty stub when absent or unrecognized.
     *
     * @param externalComplexity external complexity value
     * @param fallbackDifficulty fallback challenge difficulty
     * @return resolved complexity
     */
    public static LlmComplexity resolve(String externalComplexity, ChallengeDifficulty fallbackDifficulty) {
        LlmComplexity parsed = fromString(externalComplexity);
        if (parsed != null) {
            return parsed;
        }
        return fromDifficulty(fallbackDifficulty);
    }

    /**
     * Resolves the effective complexity with the challenge version configuration first.
     *
     * <p>The precedence is the complexity configured in the version settings, then the value
     * reported for this attempt by the corrector callback or kept from it for a deferred
     * finalization, and finally the academic difficulty stub. Blank or unrecognized values are
     * skipped in that order, so the returned complexity is never null.
     *
     * @param configuredComplexity complexity configured in the version settings
     * @param reportedComplexity complexity reported for this attempt
     * @param fallbackDifficulty fallback challenge difficulty
     * @return resolved complexity
     */
    public static LlmComplexity resolve(String configuredComplexity, String reportedComplexity,
            ChallengeDifficulty fallbackDifficulty) {
        LlmComplexity configured = fromString(configuredComplexity);
        if (configured != null) {
            return configured;
        }
        return resolve(reportedComplexity, fallbackDifficulty);
    }
}
