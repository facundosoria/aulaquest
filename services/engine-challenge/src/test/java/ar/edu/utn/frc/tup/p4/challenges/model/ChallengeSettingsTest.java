package ar.edu.utn.frc.tup.p4.challenges.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Verifies the G09-HU37 defaults, their normalization and the versioning of every option. */
class ChallengeSettingsTest {

    @Test
    void defaultsApplyWhenNoOptionsAreConfigured() {
        ChallengeSettings defaults = ChallengeSettings.defaults();

        assertThat(defaults.latePolicy()).isEqualTo(LatePolicy.ACCEPT);
        assertThat(defaults.timeLimitMinutes()).isNull();
        assertThat(defaults.onTimeLimit()).isNull();
        assertThat(defaults.cooldownMinutes()).isZero();
        assertThat(defaults.gradingMode()).isEqualTo(GradingMode.AUTOMATIC);
        assertThat(defaults.maxScore()).isEqualTo(100);
        assertThat(defaults.thresholdInclusive()).isTrue();
        assertThat(defaults.scoreRounding()).isEqualTo(ScoreRounding.HALF_UP);
        assertThat(defaults.countedAttempt()).isEqualTo(CountedAttempt.BEST);
        assertThat(defaults.coins()).isNull();
        assertThat(defaults.xp()).isNull();
        assertThat(defaults.qualityVariationEnabled()).isTrue();
        assertThat(defaults.aiAdjustmentEnabled()).isTrue();
        assertThat(defaults.itemsAllowed()).isFalse();
        assertThat(defaults.allowedItemEffects()).isEmpty();
        assertThat(defaults.maxItemsPerAttempt()).isNull();
        assertThat(defaults.llmAllowed()).isTrue();
        assertThat(defaults.llmComplexity()).isNull();
        assertThat(defaults.resultsVisibility()).isEqualTo(ResultsVisibility.ON_CORRECTION);
        assertThat(defaults.normalized()).isEqualTo(defaults);
    }

    @Test
    void withAiDisabledSwitchesOffEveryAiOptionAndKeepsTheRest() {
        ChallengeSettings defaults = ChallengeSettings.defaults();

        ChallengeSettings noAi = defaults.withAiDisabled();

        assertThat(noAi.llmAllowed()).isFalse();
        assertThat(noAi.llmComplexity()).isNull();
        assertThat(noAi.tutorMode()).isNull();
        assertThat(noAi.aiAdjustmentEnabled()).isFalse();
        assertThat(noAi.latePolicy()).isEqualTo(defaults.latePolicy());
        assertThat(noAi.gradingMode()).isEqualTo(defaults.gradingMode());
        assertThat(noAi.resultsVisibility()).isEqualTo(defaults.resultsVisibility());
        assertThat(noAi.normalized()).isEqualTo(noAi);
    }

    @Test
    void storedVersionsWithoutOptionsReadAsTheDefaults() {
        ChallengeSettings stored = new ChallengeSettings(null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(stored.normalized()).isEqualTo(ChallengeSettings.defaults());
    }

    @Test
    void normalizationPutsValuesInAComparableForm() {
        ChallengeSettings sent = withOption("timeLimitMinutes", 30);
        sent = with(sent, "allowedItemEffects", List.of("SCORE", "PROTECT_LIFE", "SCORE"));
        sent = with(sent, "xp", 300);

        ChallengeSettings normalized = sent.normalized();

        assertThat(normalized.onTimeLimit()).isNull();
        assertThat(normalized.allowedItemEffects()).containsExactly("PROTECT_LIFE", "SCORE");
        assertThat(normalized.xp()).isEqualTo(300);
        assertThat(with(normalized, "timeLimitMinutes", null).normalized().onTimeLimit()).isNull();
    }

    @Test
    void legacyExclusiveThresholdDoesNotChangeTheEffectiveSettings() {
        ChallengeSettings sent = withOption("thresholdInclusive", false);

        assertThat(sent.normalized()).isEqualTo(ChallengeSettings.defaults());
    }

    @ParameterizedTest
    @MethodSource("options")
    void everyOptionIsVersionedOnItsOwn(String option) {
        // A time limit is set so that the action at the time limit is a real choice.
        ChallengeSettings before = withOption("timeLimitMinutes", 30).normalized();
        ChallengeSettings after = with(before, option, otherValue(option, before));

        Set<VersionedField> changed = EnumSet.noneOf(VersionedField.class);
        after.normalized().collectChanges(before, changed);

        if ("itemsAllowed".equals(option)) {
            assertThat(changed).containsExactly(VersionedField.ITEMS_ALLOWED);
        } else if ("allowedItemEffects".equals(option)) {
            assertThat(changed).containsExactly(VersionedField.ALLOWED_ITEM_EFFECTS);
        } else {
            assertThat(changed).containsExactly(VersionedField.valueOf(upperSnake(option)));
        }
    }

    private static Stream<String> options() {
        return Arrays.stream(ChallengeSettings.class.getRecordComponents()).map(RecordComponent::getName)
                .filter(option -> !"thresholdInclusive".equals(option));
    }

    private static Object otherValue(String option, ChallengeSettings settings) {
        RecordComponent component = component(option);
        Object current = value(settings, component);
        Class<?> type = component.getType();
        if (type == Instant.class) {
            return Instant.parse("2030-03-01T12:00:00Z");
        }
        if (type == Integer.class) {
            return current == null ? 7 : (Integer) current + 1;
        }
        if (type == Boolean.class) {
            return !(Boolean) current;
        }
        if (type == List.class) {
            return List.of("PROTECT_LIFE");
        }
        if (type == String.class) {
            return "HIGH";
        }
        Object[] constants = type.getEnumConstants();
        return Arrays.stream(constants).filter(constant -> !constant.equals(current)).findFirst().orElseThrow();
    }

    private static ChallengeSettings withOption(String option, Object value) {
        return with(ChallengeSettings.defaults(), option, value);
    }

    private static ChallengeSettings with(ChallengeSettings settings, String option, Object value) {
        RecordComponent[] components = ChallengeSettings.class.getRecordComponents();
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int i = 0; i < components.length; i++) {
            types[i] = components[i].getType();
            values[i] = components[i].getName().equals(option) ? value : value(settings, components[i]);
        }
        try {
            Constructor<ChallengeSettings> canonical = ChallengeSettings.class.getDeclaredConstructor(types);
            return canonical.newInstance(values);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static RecordComponent component(String option) {
        return Arrays.stream(ChallengeSettings.class.getRecordComponents())
                .filter(component -> component.getName().equals(option)).findFirst().orElseThrow();
    }

    private static Object value(ChallengeSettings settings, RecordComponent component) {
        try {
            return component.getAccessor().invoke(settings);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static String upperSnake(String option) {
        return option.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }
}
