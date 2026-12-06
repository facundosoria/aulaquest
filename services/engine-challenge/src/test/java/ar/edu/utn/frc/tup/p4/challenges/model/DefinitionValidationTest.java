package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Verifies write-time policy boundaries and their exact observable violations. */
class DefinitionValidationTest {

    private final CourseParametersProvider parameters = mock(CourseParametersProvider.class);
    private final DefinitionValidation validation = new DefinitionValidation(parameters);

    @BeforeEach
    void configureRetryCeiling() {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(3));
    }

    @Test
    void acceptsConfiguredRangeBoundaries() {
        assertThat(validation.retries(0)).isZero();
        assertThat(validation.retries(3)).isEqualTo(3);
        assertThat(validation.approvalThreshold(0, ChallengeSettings.defaults())).isZero();
        assertThat(validation.approvalThreshold(100, ChallengeSettings.defaults())).isEqualTo(100);
    }

    @Test
    void explicitXpSemanticsCanBeSelectedAndEditsPreserveTheCurrentRuleWhenOmitted() {
        ChallengeSettings configured = validation.settings(body(Map.of("xp", 200)), ChallengeType.PRACTICAL);
        ChallengeSettingsBody explicit = body(Map.of("xp", 200, "xp_semantics", "MAX_PROPORTIONAL"));
        ChallengeSettingsBody omitted = body(Map.of("xp", 200));

        assertThat(validation.xpSemantics(explicit, XpSemantics.FLAT, configured))
                .isEqualTo(XpSemantics.MAX_PROPORTIONAL);
        assertThat(validation.xpSemantics(omitted, XpSemantics.FLAT, configured)).isEqualTo(XpSemantics.FLAT);
        assertThat(validation.xpSemantics(omitted, XpSemantics.MAX_PROPORTIONAL, configured))
                .isEqualTo(XpSemantics.MAX_PROPORTIONAL);
    }

    @Test
    void proportionalSemanticsRequiresConfiguredXp() {
        ChallengeSettings defaults = validation.settings(null, ChallengeType.PRACTICAL);
        ChallengeSettingsBody explicit = body(Map.of("xp_semantics", "MAX_PROPORTIONAL"));

        assertThrows(ValidationException.class,
                () -> validation.xpSemantics(explicit, XpSemantics.FLAT, defaults));
    }

    @Test
    void rejectsOutOfRangeNumbersWithTheirExactViolation() {
        assertViolation(() -> validation.retries(-1), "retries", -1,
                "retries debe estar entre 0 y 3, vino -1");
        assertViolation(() -> validation.retries(4), "retries", 4,
                "retries debe estar entre 0 y 3, vino 4");
        assertViolation(() -> validation.approvalThreshold(-1, ChallengeSettings.defaults()), "approvalThreshold", -1,
                "approvalThreshold debe estar entre 0 y 100, vino -1");
        assertViolation(() -> validation.approvalThreshold(101, ChallengeSettings.defaults()), "approvalThreshold", 101,
                "approvalThreshold debe estar entre 0 y 100, vino 101");
    }

    @Test
    void retryCeilingTracksPar13BelowAndAboveThree() {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(1));
        assertViolation(() -> validation.retries(2), "retries", 2,
                "retries debe estar entre 0 y 1, vino 2");
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(5));
        assertThat(validation.retries(4)).isEqualTo(4);
        assertThat(validation.retries(5)).isEqualTo(5);
    }

    @Test
    void preventsOverflowWhenAddingTheInitialAttempt() {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global(Integer.MAX_VALUE));
        assertThat(validation.retries(Integer.MAX_VALUE - 1)).isEqualTo(Integer.MAX_VALUE - 1);
        assertViolation(() -> validation.retries(Integer.MAX_VALUE), "retries", Integer.MAX_VALUE,
                "retries debe estar entre 0 y 2147483646, vino 2147483647");
    }

    @Test
    void unavailableCoursesDefaultsPropagateWithoutFallingBackToAnOldCeiling() {
        when(parameters.current()).thenThrow(new CourseServiceUnavailableException());
        assertThrows(CourseServiceUnavailableException.class, () -> validation.retries(1));
    }

    @Test
    void numericAbsenceFailsWithoutInventingDomainValidation() {
        assertThrows(NullPointerException.class, () -> validation.retries(null));
        assertThrows(NullPointerException.class, () -> validation.approvalThreshold(null, ChallengeSettings.defaults()));
    }

    @Test
    void openingDateCanBeOmittedOrRemainAhead() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 12, 10, 0);

        assertThat(validation.opensAt(now.plusDays(1), null, now)).isEqualTo(now.plusDays(1));
        assertThat(validation.opensAt(null, null, now)).isNull();
    }

    @Test
    void optionalDeadlineMayBeClearedAndAnUnchangedHistoricalDeadlineMayRemainPast() {
        LocalDateTime now = LocalDateTime.of(2026, 10, 12, 10, 0);
        LocalDateTime expired = now.minusDays(1);

        assertThat(validation.dueDate(null, expired, now)).isNull();
        assertThat(validation.dueDate(expired, expired, now)).isEqualTo(expired);
        assertThrows(ValidationException.class, () -> validation.dueDate(expired, null, now));
    }

    @Test
    void acceptsEveryExistingTypeAndDifficultyNameExactly() {
        for (ChallengeType type : ChallengeType.values()) {
            assertThat(validation.type(type.name())).isEqualTo(type);
        }
        for (ChallengeDifficulty difficulty : ChallengeDifficulty.values()) {
            assertThat(validation.difficulty(difficulty.name())).isEqualTo(difficulty);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"unknown", "medium", " MEDIUM ", "theoretical"})
    void rejectsUnknownCaseBlankAndAbsentEnumNames(String value) {
        assertViolation(() -> validation.type(value), "type", value, "type inv\u00E1lido: " + value);
        assertViolation(() -> validation.difficulty(value), "difficulty", value, "difficulty inv\u00E1lido: " + value);
    }

    @Test
    void absentSettingsTakeTheDefaultsWhenCreatingAndKeepTheCurrentOnesWhenEditing() {
        ChallengeSettings current = settings(body(Map.of("max_score", 10)));

        assertThat(settings(null)).isEqualTo(ChallengeSettings.defaults());
        assertThat(settings(null, current)).isSameAs(current);
    }

    @Test
    void keepsAConfiguredLlmComplexityTheRequestBodyCannotExpress() {
        ChallengeSettings current = settings(body(Map.of("llm_complexity", "high")));

        ChallengeSettings kept = settings(body(Map.of("coins", 50)), current);
        ChallengeSettings replaced = settings(body(Map.of("llm_complexity", "low")), current);
        ChallengeSettings switchedOff = settings(body(Map.of("llm_allowed", false)), current);

        assertThat(kept.llmComplexity()).isEqualTo("high");
        assertThat(replaced.llmComplexity()).isEqualTo("low");
        assertThat(switchedOff.llmComplexity()).isNull();
    }

    @Test
    void anEditWithoutTheCeilingKeepsItAndTurningLlmOffClearsIt() {
        ChallengeSettings current = settings(body(Map.of("assessment_ai_ceiling", "AGENT")));

        ChallengeSettings kept = settings(body(Map.of("coins", 50)), current);
        ChallengeSettings keptWithNull = settings(body(Map.of("llm_allowed", true)), current);
        ChallengeSettings replaced = settings(body(Map.of("assessment_ai_ceiling", "ASSISTED")), current);
        ChallengeSettings llmOff = settings(body(Map.of("llm_allowed", false)), current);
        ChallengeSettings llmBackOn = settings(body(Map.of("llm_allowed", true)), llmOff);

        assertThat(current.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(kept.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(keptWithNull.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(replaced.tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(llmOff.tutorMode()).isNull();
        assertThat(llmBackOn.tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void anEditWithoutTheTutorModeKeepsItAndTheLegacyCeilingMirrorsIt() {
        ChallengeSettings current = settings(body(Map.of("tutor_mode", "AGENT")));

        ChallengeSettings kept = settings(body(Map.of("coins", 50)), current);
        ChallengeSettings replaced = settings(body(Map.of("tutor_mode", "ASSISTED")), current);
        ChallengeSettings staleCeiling = settings(
                body(Map.of("tutor_mode", "ASSISTED", "assessment_ai_ceiling", "AGENT")), current);
        ChallengeSettings legacyWrite = settings(body(Map.of("assessment_ai_ceiling", "ASSISTED")), current);
        ChallengeSettings llmOff = settings(body(Map.of("llm_allowed", false)), current);

        assertThat(current.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(current.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(kept.tutorMode()).isEqualTo(AiPolicy.AGENT);
        assertThat(replaced.tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(replaced.tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(staleCeiling.tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(legacyWrite.tutorMode()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(llmOff.tutorMode()).isNull();
    }

    @Test
    void creatingWithoutTheTutorModeStoresTheSocraticTutor() {
        assertThat(settings(body(Map.of("coins", 50))).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(settings(null).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void creatingWithoutTheCeilingStoresTheSocraticTutor() {
        assertThat(settings(body(Map.of("coins", 50))).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
        assertThat(settings(null).tutorMode()).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void dropsAStoredLlmComplexityThatPar02DoesNotPublish() {
        ChallengeSettings legacy = SettingsValidation.validate(
                body(Map.of("llm_complexity", "HIGH")), Set.of("HIGH"), TimeLimitAction.MARK_LATE, null, null);

        ChallengeSettings kept = settings(body(Map.of("coins", 50)), legacy);

        assertThat(kept.llmComplexity()).isNull();
    }

    @Test
    void timeLimitDefaultDependsOnChallengeTypeAndPreservesExplicitActions() {
        ChallengeSettings theoretical = validation.settings(
                body(Map.of("time_limit_minutes", 30)), ChallengeType.THEORETICAL);
        ChallengeSettings practical = validation.settings(
                body(Map.of("time_limit_minutes", 30)), ChallengeType.PRACTICAL);
        ChallengeSettings explicitlyLate = validation.settings(
                body(Map.of("time_limit_minutes", 30, "on_time_limit", "MARK_LATE")), ChallengeType.THEORETICAL);
        ChallengeSettings explicitlyClosed = validation.settings(
                body(Map.of("time_limit_minutes", 30, "on_time_limit", "CLOSE")), ChallengeType.THEORETICAL);

        assertThat(theoretical.onTimeLimit()).isEqualTo(TimeLimitAction.SUBMIT);
        assertThat(practical.onTimeLimit()).isEqualTo(TimeLimitAction.MARK_LATE);
        assertThat(explicitlyLate.onTimeLimit()).isEqualTo(TimeLimitAction.MARK_LATE);
        assertThat(explicitlyClosed.onTimeLimit()).isEqualTo(TimeLimitAction.CLOSE);
    }

    @Test
    void acceptsAndNormalizesAFullConfiguration() {
        Map<String, Object> values = new HashMap<>();
        values.put("late_policy", "ACCEPT_WITH_PENALTY");
        values.put("late_penalty_percent", 20);
        values.put("time_limit_minutes", 90);
        values.put("grading_mode", "MIXED");
        values.put("max_score", 10);
        values.put("xp", 300);
        values.put("allowed_item_effects", List.of("BOOST_XP", "SHIELD"));
        values.put("max_items_per_attempt", 1);
        values.put("llm_complexity", "high");

        ChallengeSettings settings = settings(body(values));

        assertThat(settings.latePolicy()).isEqualTo(LatePolicy.ACCEPT_WITH_PENALTY);
        assertThat(settings.onTimeLimit()).isEqualTo(TimeLimitAction.MARK_LATE);
        assertThat(settings.gradingMode()).isEqualTo(GradingMode.MIXED);
        assertThat(settings.xp()).isEqualTo(300);
        assertThat(settings.allowedItemEffects()).containsExactly("BOOST_XP", "SHIELD");
        assertThat(validation.approvalThreshold(10, settings)).isEqualTo(10);
        assertViolation(() -> validation.approvalThreshold(11, settings), "approvalThreshold", 11,
                "approvalThreshold debe estar entre 0 y 10, vino 11");
    }

    @Test
    void rejectsOutOfRangeAndUnknownOptionsWithTheirSettingsPath() {
        assertViolation(() -> settings(body(Map.of("late_policy", "LATER"))), "settings.latePolicy",
                "LATER", "settings.latePolicy must be one of ACCEPT, ACCEPT_WITH_PENALTY, REJECT");
        assertViolation(() -> settings(body(Map.of("time_limit_minutes", 0))),
                "settings.timeLimitMinutes", 0, "settings.timeLimitMinutes must be between 1 and 10080");
        assertViolation(() -> settings(body(Map.of("max_score", 1001))), "settings.maxScore", 1001,
                "settings.maxScore must be between 1 and 1000");
        assertViolation(() -> settings(body(Map.of("max_items_per_attempt", 4))),
                "settings.maxItemsPerAttempt", 4, "settings.maxItemsPerAttempt must be between 0 and 3");
        assertViolation(() -> settings(body(Map.of("coins", -1))), "settings.coins", -1,
                "settings.coins must be between 0 and 100000");
        assertViolation(() -> settings(body(Map.of("xp", -1))), "settings.xp", -1,
                "settings.xp must be between 0 and 100000");
        assertViolation(() -> settings(body(Map.of("xp", 100_001))), "settings.xp", 100_001,
                "settings.xp must be between 0 and 100000");
        assertViolation(() -> settings(body(Map.of("allowed_item_effects", List.of("UNKNOWN")))),
                "settings.allowedItemEffects", "UNKNOWN",
                "settings.allowedItemEffects must be one of ABSORB_FAILURE, XP_MULTIPLIER, COIN_MULTIPLIER, SHIELD, BOOST_XP, BOOST_COINS");
        assertViolation(() -> settings(body(Map.of("grading_mode", "INVALID"))),
                "settings.gradingMode", "INVALID", "settings.gradingMode must be one of AUTOMATIC, MANUAL, MIXED");
    }



    @Test
    void afterCloseVisibilityIsRejectedWithoutACatalogCloseDate() {
        assertViolation(() -> settings(body(Map.of("results_visibility", "AFTER_CLOSE"))),
                "settings.resultsVisibility", "AFTER_CLOSE",
                "settings.resultsVisibility requires a close date,"
                        + " which the agnostic catalog does not provide (G09-HU39)");
    }

    @Test
    void everyDocumentedResultsVisibilityIsAcceptedOnWrite() {
        String[] documented = resultsVisibilityDocumentedValues();

        assertThat(documented).containsExactly("ON_CORRECTION", "IMMEDIATE");
        for (String value : documented) {
            assertThat(settings(body(Map.of("results_visibility", value))).resultsVisibility().name())
                    .isEqualTo(value);
        }
    }

    private static String[] resultsVisibilityDocumentedValues() {
        try {
            return ChallengeSettingsBody.class.getDeclaredField("resultsVisibility")
                    .getAnnotation(Schema.class).allowableValues();
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void rejectsOptionsThatContradictEachOther() {
        assertViolation(() -> settings(body(Map.of("late_policy", "ACCEPT_WITH_PENALTY"))),
                "settings.latePenaltyPercent", null,
                "settings.latePenaltyPercent is required with ACCEPT_WITH_PENALTY");
        assertViolation(() -> settings(body(Map.of("late_penalty_percent", 20))),
                "settings.latePenaltyPercent", 20,
                "settings.latePenaltyPercent only applies with ACCEPT_WITH_PENALTY");
        assertViolation(() -> settings(body(Map.of("on_time_limit", "CLOSE"))),
                "settings.onTimeLimit", "CLOSE", "settings.onTimeLimit requires settings.time_limit_minutes");
        assertViolation(() -> settings(body(Map.of("items_allowed", false, "max_items_per_attempt", 1))),
                "settings.maxItemsPerAttempt", 1, "settings.maxItemsPerAttempt requires settings.items_allowed");
        assertViolation(() -> settings(body(Map.of("llm_allowed", false, "llm_complexity", "high"))),
                "settings.llmComplexity", "high", "settings.llmComplexity requires settings.llm_allowed");
    }

    @Test
    void validatesTheLlmComplexityAgainstPar02() {
        assertThat(settings(body(Map.of("llm_complexity", "low"))).llmComplexity()).isEqualTo("low");
        assertViolation(() -> settings(body(Map.of("llm_complexity", "EXTREME"))),
                "settings.llmComplexity", "EXTREME", "settings.llmComplexity must be one of high, low, medium");
    }

    @Test
    void rejectsItemEffectsWhenItemsAreNotAllowed() {
        Map<String, Object> values = new HashMap<>();
        values.put("items_allowed", false);
        values.put("allowed_item_effects", List.of("SHIELD"));

        assertViolation(() -> settings(body(values)), "settings.allowedItemEffects",
                List.of("SHIELD"), "settings.allowedItemEffects requires settings.items_allowed");
    }

    @Test
    void rejectsMoreItemEffectsThanTheInstalledOnes() {
        List<String> tooMany = List.of("ABSORB_FAILURE", "XP_MULTIPLIER", "COIN_MULTIPLIER",
                "SHIELD", "BOOST_XP", "BOOST_COINS", "SHIELD");

        assertViolation(() -> settings(body(Map.of("allowed_item_effects", tooMany))),
                "settings.allowedItemEffects", tooMany,
                "settings.allowedItemEffects must list at most 6 effects");
    }

    @Test
    void rejectsAnItemEffectListCarryingANullEntry() {
        List<String> withNull = Arrays.asList("SHIELD", null);

        assertViolation(() -> settings(body(Map.of("allowed_item_effects", withNull))),
                "settings.allowedItemEffects", null,
                "settings.allowedItemEffects must not be null");
    }

    private ChallengeSettings settings(ChallengeSettingsBody body) {
        return validation.settings(body, ChallengeType.PRACTICAL);
    }

    private ChallengeSettings settings(ChallengeSettingsBody body, ChallengeSettings current) {
        return validation.settings(body, current, ChallengeType.PRACTICAL);
    }

    private static ChallengeSettingsBody body(Map<String, Object> wireValues) {
        RecordComponent[] components = ChallengeSettingsBody.class.getRecordComponents();
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int i = 0; i < components.length; i++) {
            types[i] = components[i].getType();
            values[i] = wireValues.get(components[i].getName().replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase());
        }
        try {
            return ChallengeSettingsBody.class.getDeclaredConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void assertViolation(
            ThrowingCallable call, String field, Object rejectedValue, String message) {
        ValidationException violation = assertThrows(ValidationException.class, call::call);
        assertThat(violation.getField()).isEqualTo(field);
        assertThat(violation.getRejectedValue()).isEqualTo(rejectedValue);
        assertThat(violation.getMessage()).isEqualTo(message);
    }
}
