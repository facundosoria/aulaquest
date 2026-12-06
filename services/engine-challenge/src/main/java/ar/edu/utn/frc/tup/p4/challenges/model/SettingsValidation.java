package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Write-time checks of the G09-HU37 settings; stored rows are not rechecked. */
final class SettingsValidation {
    /** Prefix of every settings field in a validation error. */
    private static final String PREFIX = "settings.";
    /** Largest percentage. */
    private static final int MAX_PERCENT = 100;
    /** Longest duration or wait, one week in minutes. */
    private static final int MAX_MINUTES = 10_080;
    /** Highest score scale. */
    private static final int MAX_SCALE = 1000;
    /** Engine limit for an explicit challenge coin amount. */
    private static final int MAX_COINS = 100_000;
    /** Most items a challenge may reserve per attempt. */
    private static final int MAX_ITEMS = ChallengeSettings.MAX_ITEMS_PER_ATTEMPT;
    /** Highest experience amount until Backoffice publishes a ceiling. */
    private static final int MAX_XP = 100_000;

    /** Tutor types a challenge may grant; turning the AI off is llm_allowed false. */
    private static final List<String> TUTOR_MODES = List.of("SOCRATIC_TUTOR", "ASSISTED", "AGENT");

    private SettingsValidation() {
    }

    /** Validates the wire settings and returns them normalized, keeping the tutor mode the request omits.
     * @param body settings sent by the professor
     * @param llmComplexities complexities defined in PAR-02
     * @param defaultTimeLimitAction action default for the owning challenge type
     * @param configuredComplexity complexity of the edited version, if any
     * @param configuredTutor tutor mode of the edited version, or null when none
     * @return normalized settings
     */
    @SuppressWarnings("PMD.CommentSize")
    static ChallengeSettings validate(
            ChallengeSettingsBody body, Set<String> llmComplexities, TimeLimitAction defaultTimeLimitAction,
            String configuredComplexity, AiPolicy configuredTutor) {
        ChallengeSettings settings = new ChallengeSettings(
                parse(LatePolicy.class, "latePolicy", body.latePolicy()),
                range("latePenaltyPercent", body.latePenaltyPercent(), 1, MAX_PERCENT),
                range("timeLimitMinutes", body.timeLimitMinutes(), 1, MAX_MINUTES),
                parse(TimeLimitAction.class, "onTimeLimit", body.onTimeLimit()),
                range("cooldownMinutes", body.cooldownMinutes(), 0, MAX_MINUTES),
                parse(GradingMode.class, "gradingMode", body.gradingMode()),
                range("maxScore", body.maxScore(), 1, MAX_SCALE), body.thresholdInclusive(),
                parse(ScoreRounding.class, "scoreRounding", body.scoreRounding()),
                parse(CountedAttempt.class, "countedAttempt", body.countedAttempt()),
                range("coins", body.coins(), 0, MAX_COINS), range("xp", body.xp(), 0, MAX_XP),
                body.qualityVariationEnabled(), body.aiAdjustmentEnabled(), body.itemsAllowed(),
                ItemSettingsValidation.effects(body.allowedItemEffects()),
                range("maxItemsPerAttempt", body.maxItemsPerAttempt(), 0, MAX_ITEMS),
                body.llmAllowed(), keptComplexity(body, llmComplexities, configuredComplexity),
                tutorMode(body, configuredTutor),
                parse(ResultsVisibility.class, "resultsVisibility", body.resultsVisibility()),
                parse(CorrectionRelease.class, "correctionRelease", body.correctionRelease()));
        checkLatePenalty(settings);
        checkTimeLimit(settings);
        checkResultsVisibility(settings);
        ChallengeSettings normalized = settings.normalized(defaultTimeLimitAction);
        ItemSettingsValidation.checkItems(normalized, body.itemsAllowed());
        checkLlm(normalized, llmComplexities);
        return normalized;
    }

    /** Complexity of the edited version when the request cannot express it.
     * An unrelated save must not erase it; the form never sends this option.
     * @param body settings sent by the professor
     * @param llmComplexities complexities defined in PAR-02
     * @param configuredComplexity complexity of the edited version, if any
     * @return complexity to store, or null when there is none
     */
    private static String keptComplexity(
            ChallengeSettingsBody body, Set<String> llmComplexities, String configuredComplexity) {
        if (body.llmComplexity() != null) {
            return body.llmComplexity();
        }
        boolean llmAllowed = body.llmAllowed() == null || body.llmAllowed();
        if (!llmAllowed || configuredComplexity == null || !llmComplexities.contains(configuredComplexity)) {
            return null;
        }
        return configuredComplexity;
    }

    /** Resolves the tutor mode and checks it depends on the LLM permission.
     * The tutor mode wins; the deprecated exam ceiling is read as the tutor mode when no tutor mode is sent,
     * so a client that echoes a stale ceiling cannot undo a new tutor mode. When both are absent the
     * configured value stays.
     * @param body settings sent by the professor
     * @param configuredTutor tutor mode of the edited version, kept when the request omits both fields
     * @return the tutor mode to store, or null when there is none
     */
    @SuppressWarnings("PMD.CommentSize")
    private static AiPolicy tutorMode(ChallengeSettingsBody body, AiPolicy configuredTutor) {
        AiPolicy tutor = parse(AiPolicy.class, "tutorMode", body.tutorMode());
        AiPolicy legacy = parse(AiPolicy.class, "assessmentAiCeiling", body.assessmentAiCeiling());
        if (tutor == AiPolicy.NONE) {
            throw notAllowed("tutorMode", tutor.name(), TUTOR_MODES);
        }
        if (legacy == AiPolicy.NONE) {
            throw notAllowed("assessmentAiCeiling", legacy.name(), TUTOR_MODES);
        }
        if (Boolean.FALSE.equals(body.llmAllowed())) {
            if (tutor != null) {
                throw requires("tutorMode", tutor.name(), "requires settings.llm_allowed", "settings.llm_allowed");
            }
            if (legacy != null) {
                throw requires("assessmentAiCeiling", legacy.name(), "requires settings.llm_allowed",
                        "settings.llm_allowed");
            }
        }
        if (tutor != null) {
            return tutor;
        }
        return legacy == null ? configuredTutor : legacy;
    }

    private static void checkLatePenalty(ChallengeSettings settings) {
        boolean penalized = settings.latePolicy() == LatePolicy.ACCEPT_WITH_PENALTY;
        if (penalized && settings.latePenaltyPercent() == null) {
            throw required("latePenaltyPercent", "is required with ACCEPT_WITH_PENALTY");
        }
        if (!penalized && settings.latePenaltyPercent() != null) {
            throw requires("latePenaltyPercent", settings.latePenaltyPercent(), "only applies with ACCEPT_WITH_PENALTY",
                    "settings.late_policy");
        }
    }

    private static void checkTimeLimit(ChallengeSettings settings) {
        if (settings.onTimeLimit() != null && settings.timeLimitMinutes() == null) {
            throw requires("onTimeLimit", settings.onTimeLimit().name(), "requires settings.time_limit_minutes",
                    "settings.time_limit_minutes");
        }
    }

    private static void checkResultsVisibility(ChallengeSettings settings) {
        if (settings.resultsVisibility() == ResultsVisibility.AFTER_CLOSE) {
            String path = PREFIX + "resultsVisibility";
            throw ValidationException.invalidValue(
                    path + " requires a close date, which the agnostic catalog does not provide (G09-HU39)", path,
                    ResultsVisibility.AFTER_CLOSE.name());
        }
    }

    private static void checkLlm(ChallengeSettings settings, Set<String> llmComplexities) {
        String complexity = settings.llmComplexity();
        if (complexity == null) {
            return;
        }
        if (!settings.llmAllowed()) {
            throw requires("llmComplexity", complexity, "requires settings.llm_allowed", "settings.llm_allowed");
        }
        if (!llmComplexities.contains(complexity)) {
            List<String> allowed = llmComplexities.stream().sorted().toList();
            throw notAllowed("llmComplexity", complexity, allowed);
        }
    }

    private static Integer range(String field, Integer value, int minimum, int maximum) {
        if (value != null && (value < minimum || value > maximum)) {
            throw outOfRange(field, value, minimum, maximum, "must be between " + minimum + " and " + maximum);
        }
        return value;
    }

    static <E extends Enum<E>> E parse(Class<E> type, String field, String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(type.getEnumConstants())
                .filter(constant -> constant.name().equals(value))
                .findFirst()
                .orElseThrow(() -> notAllowed(field, value,
                        Arrays.stream(type.getEnumConstants()).map(Enum::name).toList()));
    }

    static ValidationException required(String field, String reason) {
        String path = PREFIX + field;
        return ValidationException.required(path + " " + reason, path);
    }

    static ValidationException requires(String field, Object value, String reason, String dependsOn) {
        String path = PREFIX + field;
        return ValidationException.requires(path + " " + reason, path, value, dependsOn);
    }

    private static ValidationException outOfRange(String field, Object value, Number min, Number max, String reason) {
        String path = PREFIX + field;
        return ValidationException.outOfRange(path + " " + reason, path, value, min, max);
    }

    static ValidationException notAllowed(String field, Object value, List<String> allowed) {
        String path = PREFIX + field;
        return ValidationException.notAllowed(path + " must be one of " + String.join(", ", allowed), path, value,
                allowed);
    }
}
