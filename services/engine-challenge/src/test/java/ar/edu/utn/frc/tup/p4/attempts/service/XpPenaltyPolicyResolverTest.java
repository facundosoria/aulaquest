package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Every cohort configuration state of the retry XP penalty (D6). */
class XpPenaltyPolicyResolverTest {
    private static final UUID COHORT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String ENABLED = "t03.xp_penalty.enabled";
    private static final String PER_RETRY = "t03.xp_penalty.per_retry_percent";
    private static final String PER_LIFE = "t03.xp_penalty.per_life_lost_percent";
    private static final String PER_RECOVERY = "t03.xp_penalty.per_recovery_percent";
    private static final String MAX = "t03.xp_penalty.max_percent";

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final XpPenaltyPolicyResolver resolver = new XpPenaltyPolicyResolver(meters);

    @Test
    void noKeysMeansDisabledWithoutAWarning() {
        assertThat(resolve(Map.of())).isEqualTo(XpPenaltySettings.disabled());
        assertThat(incomplete()).isZero();
    }

    @Test
    void enabledFalseMeansDisabledWithoutAWarning() {
        assertThat(resolve(complete(false))).isEqualTo(XpPenaltySettings.disabled());
        assertThat(incomplete()).isZero();
    }

    @Test
    void aCompleteEnabledPolicyIsApplied() {
        assertThat(resolve(complete(true))).isEqualTo(new XpPenaltySettings(true, 10, 15, 20, 70));
    }

    @Test
    void anEnabledPolicyWithAMissingOrInvalidKeyIsDisabledAndCounted() {
        Map<String, Object> missing = new HashMap<>(complete(true));
        missing.remove(PER_LIFE);
        Map<String, Object> outOfRange = new HashMap<>(complete(true));
        outOfRange.put(MAX, 101);
        Map<String, Object> noEnabled = new HashMap<>(complete(true));
        noEnabled.remove(ENABLED);

        assertThat(resolve(missing)).isEqualTo(XpPenaltySettings.disabled());
        assertThat(resolve(outOfRange)).isEqualTo(XpPenaltySettings.disabled());
        assertThat(resolve(noEnabled)).isEqualTo(XpPenaltySettings.disabled());
        assertThat(incomplete()).isEqualTo(3);
    }

    @Test
    void theFrozenPolicyRoundTripsAndAnOldSnapshotDecodesAsDisabled() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CourseParameters parameters = cohort(complete(true));
        AttemptRewardParametersSnapshot frozen =
                AttemptRewardParametersSnapshot.from(parameters, resolver.resolve(parameters, COHORT));
        String legacy = mapper.writeValueAsString(AttemptRewardParametersSnapshot.from(cohort(Map.of())))
                .replaceAll(",\"optionalVersions\":\\{[^}]*\\}", "")
                .replaceAll(",\"xpPenalty\":\\{[^}]*\\}", "");

        RewardSnapshotReader reader = new RewardSnapshotReader(mapper);
        AttemptRewardParametersSnapshot decoded = reader.decode(mapper.writeValueAsString(frozen));

        assertThat(decoded.xpPenalty()).isEqualTo(new XpPenaltySettings(true, 10, 15, 20, 70));
        assertThat(decoded.optionalVersions()).containsEntry(MAX, 1);
        assertThat(legacy).doesNotContain("xpPenalty");
        assertThat(reader.decode(legacy).xpPenalty().enabled()).isFalse();
    }

    private XpPenaltySettings resolve(Map<String, Object> optional) {
        return resolver.resolve(cohort(optional), COHORT);
    }

    private double incomplete() {
        return meters.counter("engine.xp_penalty.policy_incomplete").count();
    }

    private static Map<String, Object> complete(boolean enabled) {
        return Map.of(ENABLED, enabled, PER_RETRY, 10, PER_LIFE, 15, PER_RECOVERY, 20, MAX, 70);
    }

    private static CourseParameters cohort(Map<String, Object> optional) {
        Map<String, CourseConfigurationResponse.ParameterValue> values = new HashMap<>();
        values.put("PAR-01", value(Map.of("easy", 100, "medium", 250, "hard", 500)));
        values.put("PAR-02", value(Map.of("low", 10, "medium", 20, "high", 30)));
        values.put("PAR-03", value(Map.of("mandatory", 100, "optional", 50)));
        values.put("PAR-04", value(15));
        values.put("PAR-05", value(20));
        values.put("PAR-13", value(3));
        optional.forEach((key, val) -> values.put(key, value(val)));
        return CourseParameters.fromConfiguration(new CourseConfigurationResponse(COHORT, 4L, values), COHORT);
    }

    private static CourseConfigurationResponse.ParameterValue value(Object value) {
        return new CourseConfigurationResponse.ParameterValue(value, 1);
    }
}
