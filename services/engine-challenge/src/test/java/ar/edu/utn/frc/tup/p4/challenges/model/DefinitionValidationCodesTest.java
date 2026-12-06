package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.challenges.CourseParametersFixtures;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSettingsBody;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * Verifies the errors[] code and params each academic and settings rule carries
 * (issue #270, part 3). Messages are covered by {@link DefinitionValidationTest}.
 */
class DefinitionValidationCodesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 15, 12, 0);

    private final CourseParametersProvider parameters = mock(CourseParametersProvider.class);
    private final DefinitionValidation validation = new DefinitionValidation(parameters);

    @BeforeEach
    void configureCatalog() {
        when(parameters.current()).thenReturn(CourseParametersFixtures.global());
    }

    // --- Academic definition -----------------------------------------------------------------

    @Test
    void aFutureOpeningIsKeptWithoutAnyDeadlineRule() {
        assertThat(validation.opensAt(NOW.plusDays(30), null, NOW)).isEqualTo(NOW.plusDays(30));
    }

    @Test
    void anOpeningThatAlreadyPassedIsDroppedInsteadOfRejected() {
        assertThat(validation.opensAt(NOW.minusMinutes(1), null, NOW)).isNull();
    }

    @Test
    void anOpeningOnTheDueDateAlsoRequiresTheDueDate() {
        ValidationException failure = failure(() -> validation.opensAt(NOW.plusDays(2), NOW.plusDays(2), NOW));

        assertThat(failure.getField()).isEqualTo("opensAt");
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "due_date"));
    }

    @Test
    void anOpeningAfterTheDueDateRequiresThatDueDate() {
        ValidationException failure = failure(() -> validation.opensAt(NOW.plusDays(5), NOW.plusDays(2), NOW));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "due_date"));
    }

    @Test
    void everyRequiresValueUsesTheSnakeCaseWireName() {
        List<Executable> rules = List.of(
                () -> validation.opensAt(NOW.plusDays(5), NOW.plusDays(2), NOW),
                () -> settings(body(Map.of("late_penalty_percent", 20))),
                () -> settings(body(Map.of("on_time_limit", "CLOSE"))),
                () -> settings(body(Map.of("llm_allowed", false, "llm_complexity", "high"))));

        assertThat(rules).allSatisfy(rule -> assertThat(failure(rule).getParams().get("requires")).asString()
                .matches("[a-z0-9_.]+"));
    }

    @Test
    void tooManyRetriesNameTheirRange() {
        ValidationException failure = failure(() -> validation.retries(4));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(failure.getParams()).containsEntry("min", 0).containsEntry("max", 3);
    }

    @Test
    void negativeRetriesNameTheSameRange() {
        ValidationException failure = failure(() -> validation.retries(-1));

        assertThat(failure.getParams()).containsEntry("min", 0).containsEntry("max", 3);
    }

    @Test
    void aThresholdAboveOneHundredNamesItsRange() {
        ValidationException failure = failure(() -> validation.approvalThreshold(101, ChallengeSettings.defaults()));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(failure.getParams()).containsEntry("max", 100);
    }

    @Test
    void anUnknownDifficultyListsTheAcceptedOnes() {
        ValidationException failure = failure(() -> validation.difficulty("EXTREME"));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(failure.getParams()).containsEntry("allowed", List.of("BASIC", "MEDIUM", "ADVANCED"));
    }

    @Test
    void anUnknownTypeListsTheAcceptedOnes() {
        ValidationException failure = failure(() -> validation.type("QUIZ"));

        assertThat(failure.getParams()).containsEntry("allowed", List.of("THEORETICAL", "PRACTICAL"));
    }

    // --- Settings ----------------------------------------------------------------------------

    @Test
    void anUnknownLatePolicyListsTheAcceptedOnes() {
        ValidationException failure = failure(() -> settings(body(Map.of("late_policy", "LATER"))));

        assertThat(failure.getField()).isEqualTo("settings.latePolicy");
        assertThat(failure.getParams()).containsEntry("allowed", List.of("ACCEPT", "ACCEPT_WITH_PENALTY", "REJECT"));
    }

    @Test
    void aTimeLimitOutsideItsRangeNamesTheRange() {
        ValidationException failure = failure(() -> settings(body(Map.of("time_limit_minutes", 0))));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(failure.getParams()).containsEntry("min", 1).containsEntry("max", 10080);
    }

    @Test
    void aMaxScoreOutsideItsRangeNamesTheRange() {
        ValidationException failure = failure(() -> settings(body(Map.of("max_score", 1001))));

        assertThat(failure.getParams()).containsEntry("min", 1).containsEntry("max", 1000);
    }

    @Test
    void anXpAmountOutsideItsRangeNamesItsRange() {
        ValidationException failure = failure(() -> settings(body(Map.of("xp", 100_001))));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(failure.getParams()).containsEntry("min", 0).containsEntry("max", 100_000);
    }

    @Test
    void aMissingLatePenaltyIsRequired() {
        ValidationException failure = failure(() -> settings(
                body(Map.of("late_policy", "ACCEPT_WITH_PENALTY"))));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_REQUIRED);
        assertThat(failure.getField()).isEqualTo("settings.latePenaltyPercent");
    }

    @Test
    void aLatePenaltyWithoutThePenaltyPolicyRequiresThatPolicy() {
        ValidationException failure = failure(() -> settings(body(Map.of("late_penalty_percent", 20))));

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "settings.late_policy"));
    }

    @Test
    void aTimeLimitActionWithoutTimeLimitRequiresTheTimeLimit() {
        ValidationException failure = failure(() -> settings(body(Map.of("on_time_limit", "CLOSE"))));

        assertThat(failure.getParams()).containsExactlyEntriesOf(
                Map.of("requires", "settings.time_limit_minutes"));
    }

    @Test
    void anItemLimitWithoutItemsRequiresTheItemsSwitch() {
        ValidationException failure = failure(() -> settings(
                body(Map.of("items_allowed", false, "max_items_per_attempt", 1))));

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "settings.items_allowed"));
    }

    @Test
    void itemEffectsWithoutItemsRequireTheItemsSwitch() {
        Map<String, Object> values = new HashMap<>();
        values.put("items_allowed", false);
        values.put("allowed_item_effects", List.of("SHIELD"));

        ValidationException failure = failure(() -> settings(body(values)));

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "settings.items_allowed"));
    }

    @Test
    void aComplexityWithoutLlmRequiresTheLlmSwitch() {
        ValidationException failure = failure(() -> settings(
                body(Map.of("llm_allowed", false, "llm_complexity", "high"))));

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "settings.llm_allowed"));
    }

    @Test
    void anUnknownComplexityListsTheConfiguredOnesInOrder() {
        ValidationException failure = failure(() -> settings(body(Map.of("llm_complexity", "EXTREME"))));

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("allowed", List.of("high", "low", "medium")));
    }

    @Test
    void tooManyItemEffectsAreTooLong() {
        List<String> tooMany = List.of("SHIELD", "BOOST_XP", "BOOST_COINS", "ABSORB_FAILURE", "XP_MULTIPLIER",
                "COIN_MULTIPLIER", "SHIELD");

        ValidationException failure = failure(() -> settings(body(Map.of("allowed_item_effects", tooMany))));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_TOO_LONG);
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("max", 6));
    }

    @Test
    void aNullItemEffectIsRequired() {
        ValidationException failure = failure(() -> settings(
                body(Map.of("allowed_item_effects", Arrays.asList("SHIELD", null)))));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void everySettingsRuleKeepsTheGenericValidationProblemCode() {
        ValidationException failure = failure(() -> settings(body(Map.of("max_score", 0))));

        assertThat(failure.getCode()).isEqualTo(EngineErrorCode.VALIDATION_ERROR);
    }

    private static ValidationException failure(Executable call) {
        return assertThrows(ValidationException.class, call);
    }

    private ChallengeSettings settings(ChallengeSettingsBody body) {
        return validation.settings(body, ChallengeType.PRACTICAL);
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
}
