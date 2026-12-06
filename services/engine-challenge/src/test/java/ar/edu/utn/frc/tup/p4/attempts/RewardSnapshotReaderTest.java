package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;

/** Verifies the strict frozen-snapshot reader. */
class RewardSnapshotReaderTest {
    private final RewardSnapshotReader reader = new RewardSnapshotReader(new ObjectMapper());

    @Test
    void readsTheCompleteFrozenSnapshotValues() {
        AttemptRewardParametersSnapshot decoded = reader.decode(AttemptParameterFixtures.rewardSnapshot());

        assertThat(decoded.xpFor("medium")).isEqualTo(250);
        assertThat(decoded.versions()).containsEntry("PAR-13", 1);
        assertThat(decoded.coinsFor(true)).isEqualTo(100);
        assertThat(decoded.coinsFor(false)).isEqualTo(50);
        assertThat(decoded.maxRetries()).isEqualTo(3);
        assertThat(decoded.configurationRevision()).isZero();
    }

    @Test
    void missingOrBlankSnapshotIsRejectedInsteadOfUsingDefaults() {
        assertThatThrownBy(() -> reader.decode(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
        assertThatThrownBy(() -> reader.decode("  "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @Test
    void oldSnapshotShapeWithoutCoinsRetriesAndRevisionIsRejected() throws Exception {
        String stored = new ClassPathResource("historical/reward-snapshot.json")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> reader.decode(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @Test
    void missingConfigurationRevisionIsRejectedInsteadOfBecomingZero() {
        String stored = """
                {"xpByDifficulty":{"easy":100,"medium":250,"hard":500},
                 "personalizedXpByComplexity":{"low":10,"medium":20,"high":30},
                 "qualityVariationPercent":15,"aiBonusPenaltyPercent":20,
                 "versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},
                 "coinsByRequirement":{"mandatory":100,"optional":50},
                 "maxRetries":3}
                """;

        assertThatThrownBy(() -> reader.decode(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @Test
    void jsonNullIsRejectedInsteadOfReturningANullSnapshot() {
        assertThatThrownBy(() -> reader.decode("null"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @Test
    void missingPercentageIsRejectedInsteadOfBecomingZero() {
        String stored = """
                {"xpByDifficulty":{"easy":100,"medium":250,"hard":500},
                 "personalizedXpByComplexity":{"low":10,"medium":20,"high":30},
                 "aiBonusPenaltyPercent":20,
                 "versions":{"PAR-01":1,"PAR-02":1,"PAR-03":1,"PAR-04":1,"PAR-05":1,"PAR-13":1},
                 "coinsByRequirement":{"mandatory":100,"optional":50},
                 "maxRetries":3,"configurationRevision":0}
                """;

        assertThatThrownBy(() -> reader.decode(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "15.5"})
    void invalidPercentageIsRejectedInsteadOfBecomingAnInteger(String percentage) {
        String stored = AttemptParameterFixtures.rewardSnapshot().replace(
                "\"qualityVariationPercent\":15", "\"qualityVariationPercent\":" + percentage);

        assertThatThrownBy(() -> reader.decode(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }

    @Test
    void malformedSnapshotFailsInsteadOfFallingBack() {
        assertThatThrownBy(() -> reader.decode("{"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt reward parameters are invalid");
    }
}
