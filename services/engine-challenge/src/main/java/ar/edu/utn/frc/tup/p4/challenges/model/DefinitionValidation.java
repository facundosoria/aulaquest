package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.time.LocalDateTime;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;

/** Write-time PAR-13 validation; historical versions are not revalidated. */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public final class DefinitionValidation {

    /** One initial attempt plus retries must fit the persisted integer counters. */
    private static final int MAX_SAFE_RETRIES = Integer.MAX_VALUE - 1;
    /** Global Courses defaults, the cached catalog that supplies the retry ceiling and PAR-02. */
    private final CourseParametersProvider parameters;

    /** Validates retries against the current PAR-13 ceiling.
     * @param value requested retries
     * @return unchanged valid value
     */
    public Integer retries(Integer value) {
        int maximum = Math.min(parameters.current().maxRetries(), MAX_SAFE_RETRIES);
        return inRange("retries", value, maximum);
    }

    /** Validates the approval threshold against the configured score scale (G09-HU37).
     * @param value requested threshold
     * @param settings validated settings of the same version
     * @return unchanged valid value
     */
    public Integer approvalThreshold(Integer value, ChallengeSettings settings) {
        return inRange("approvalThreshold", value, settings.maxScore());
    }

    /** Validates an optional deadline; a changed value must lie in the future.
     * @param value requested deadline, or null to remove it
     * @param current deadline of the edited version, or null on creation
     * @param now current time in the application zone
     * @return unchanged valid deadline, or null when absent
     */
    public LocalDateTime dueDate(LocalDateTime value, LocalDateTime current, LocalDateTime now) {
        if (value == null) {
            return null;
        }
        if (!value.equals(current) && !value.isAfter(now)) {
            throw new ValidationException("dueDate must be in the future, came " + value, "dueDate", value);
        }
        return value;
    }

    /** Validates an opening date against the deadline and drops one that has already passed.
     * @param value opening date sent by the professor, or null
     * @param dueDate submission deadline of the same definition, or null
     * @param now current time in the application zone
     * @return the opening date still ahead, or null when the challenge opens as soon as it is published
     */
    public LocalDateTime opensAt(LocalDateTime value, LocalDateTime dueDate, LocalDateTime now) {
        if (value == null || !value.isAfter(now)) {
            return null;
        }
        if (dueDate != null && !value.isBefore(dueDate)) {
            throw ValidationException.requires("opensAt must be before dueDate, came " + value, "opensAt", value,
                    "due_date");
        }
        return value;
    }

    /** Validates the settings of a new challenge; absent ones take
     * type-specific defaults.
     * @param body settings sent by the professor, or null
     * @param type owning challenge type
     * @return normalized settings
     */
    public ChallengeSettings settings(ChallengeSettingsBody body, ChallengeType type) {
        return settings(body, ChallengeSettings.defaults(), type);
    }

    /** Validates edited settings; absent settings keep the current ones, and so does the current
     * LLM complexity when the request omits it, since the authoring form cannot send that option.
     * @param body settings sent by the professor, or null
     * @param current settings of the version being edited
     * @param type owning challenge type
     * @return normalized settings
     */
    public ChallengeSettings settings(ChallengeSettingsBody body, ChallengeSettings current, ChallengeType type) {
        if (body == null) {
            return current;
        }
        TimeLimitAction defaultTimeLimitAction = type == ChallengeType.THEORETICAL
                ? TimeLimitAction.SUBMIT : TimeLimitAction.MARK_LATE;
        return SettingsValidation.validate(
                body, parameters.current().personalizedXpByComplexity().keySet(), defaultTimeLimitAction,
                current.llmComplexity(), current.tutorMode());
    }

    /** Resolves the explicitly selected XP rule, preserving it on edits that omit the marker.
     * @param body settings request
     * @param currentSemantics rule on the version being edited, or null on creation
     * @param settings normalized settings for the proposed version
     * @return selected rule
     */
    public XpSemantics xpSemantics(ChallengeSettingsBody body, XpSemantics currentSemantics,
            ChallengeSettings settings) {
        XpSemantics selected = body == null || body.xpSemantics() == null
                ? (currentSemantics == null ? XpSemantics.forNewVersion(settings.xp())
                        : XpSemantics.fromStored(currentSemantics))
                : parseXpSemantics(body.xpSemantics());
        if (selected == XpSemantics.MAX_PROPORTIONAL && settings.xp() == null) {
            throw ValidationException.invalidValue(
                    "MAX_PROPORTIONAL requires xp to be configured", "xp_semantics",
                    body == null ? null : body.xpSemantics());
        }
        return selected;
    }

    private static XpSemantics parseXpSemantics(String value) {
        return Arrays.stream(XpSemantics.values())
                .filter(semantics -> semantics.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ValidationException.notAllowed("xp_semantics must be FLAT or MAX_PROPORTIONAL",
                        "xp_semantics", value, Arrays.stream(XpSemantics.values()).map(Enum::name).toList()));
    }

    /** Parses an exact challenge-type name.
     * @param value incoming type name
     * @return corresponding type
     */
    public ChallengeType type(String value) {
        return parseEnum(ChallengeType.class, "type", value);
    }

    /** Parses an exact academic-difficulty name.
     * @param value incoming difficulty name
     * @return corresponding difficulty
     */
    public ChallengeDifficulty difficulty(String value) {
        return parseEnum(ChallengeDifficulty.class, "difficulty", value);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String field, String value) {
        // Existing violation messages are wire values, not newly translated copy.
        return Arrays.stream(type.getEnumConstants())
                .filter(constant -> constant.name().equals(value))
                .findFirst()
                .orElseThrow(() -> ValidationException.notAllowed(field + " inválido: " + value, field, value,
                        Arrays.stream(type.getEnumConstants()).map(Enum::name).toList()));
    }

    private static Integer inRange(String field, Integer value, int maximum) {
        // HTTP validates absence separately; keep the legacy null outcome here.
        if (value < 0 || value > maximum) {
            throw ValidationException.outOfRange(
                    field + " debe estar entre 0 y " + maximum + ", vino " + value, field, value, 0, maximum);
        }
        return value;
    }
}
