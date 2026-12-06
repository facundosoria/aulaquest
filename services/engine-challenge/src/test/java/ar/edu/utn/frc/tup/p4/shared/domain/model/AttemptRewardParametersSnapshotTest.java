package ar.edu.utn.frc.tup.p4.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Protects the reward catalog frozen when an attempt is opened. */
class AttemptRewardParametersSnapshotTest {

    @Test
    void copiesEveryCatalogMapWhenCreatingTheAttemptSnapshot() {
        Map<String, Integer> xp = new HashMap<>(xp());
        Map<String, Integer> personalized = new HashMap<>(complexities());
        Map<String, Integer> versions = new HashMap<>(versions());
        CourseParameters parameters = new CourseParameters(
                xp, personalized, 15, 20, 3, coins(), versions, 11L, null, null);

        AttemptRewardParametersSnapshot snapshot = AttemptRewardParametersSnapshot.from(parameters);
        xp.put("easy", 999);
        personalized.put("low", 999);
        versions.put("PAR-01", 999);

        assertThat(snapshot.xpByDifficulty()).containsEntry("easy", 100);
        assertThat(snapshot.personalizedXpByComplexity()).containsEntry("low", 10);
        assertThat(snapshot.versions()).containsEntry("PAR-01", 2);
        assertThat(snapshot.coinsByRequirement()).containsEntry("mandatory", 100);
        assertThat(snapshot.maxRetries()).isEqualTo(3);
        assertThat(snapshot.configurationRevision()).isEqualTo(11L);
        assertThatThrownBy(() -> snapshot.xpByDifficulty().put("hard", 500))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsAnUnknownPinnedDifficultyInsteadOfReturningZero() {
        assertThatThrownBy(() -> snapshot().xpFor("legendary"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("legendary");
    }

    @Test
    void acceptsCustomDifficultyKeysAndQueriesHasDifficulty() {
        Map<String, Integer> xpWithCustom = new HashMap<>(xp());
        xpWithCustom.put("expert", 750);
        AttemptRewardParametersSnapshot snapshot = new AttemptRewardParametersSnapshot(
                xpWithCustom, complexities(), 15, 20, versions(), coins(), 3, 0L, null, null);

        assertThat(snapshot.hasDifficulty("expert")).isTrue();
        assertThat(snapshot.xpFor("expert")).isEqualTo(750);
        assertThat(snapshot.hasDifficulty("unknown")).isFalse();
        assertThat(snapshot.hasDifficulty(null)).isFalse();
    }

    @Test
    void selectsTheFrozenCoinAmountByChallengeRequirement() {
        assertThat(snapshot().coinsFor(true)).isEqualTo(100);
        assertThat(snapshot().coinsFor(false)).isEqualTo(50);
    }

    @Test
    void rejectsSnapshotsWithoutCoinsRetriesOrRevision() {
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, versions(),
                Map.of("mandatory", 100), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coinsByRequirement");
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, versions(), coins(), 0, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxRetries");
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, versions(), coins(), 3, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("configurationRevision");
    }

    @Test
    void rejectsIncompleteMapsInsteadOfTreatingThemAsZeroRewards() {
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                Map.of("easy", 100), complexities(), 15, 20, versions(), coins(), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("xpByDifficulty");
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), Map.of("low", 10), 15, 20, versions(), coins(), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("personalizedXpByComplexity");
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, Map.of("PAR-01", 1), coins(), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("versions");
    }

    @Test
    void rejectsInvalidPercentagesAndNegativeValues() {
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                Map.of("easy", -1, "medium", 250, "hard", 500), complexities(),
                15, 20, versions(), coins(), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 101, 20, versions(), coins(), 3, 0L, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, versions(), coins(), 3, -1L, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AttemptRewardParametersSnapshot snapshot() {
        return new AttemptRewardParametersSnapshot(
                xp(), complexities(), 15, 20, versions(), coins(), 3, 11L, null, null);
    }

    private static Map<String, Integer> xp() {
        return Map.of("easy", 100, "medium", 250, "hard", 500);
    }

    private static Map<String, Integer> complexities() {
        return Map.of("low", 10, "medium", 20, "high", 30);
    }

    private static Map<String, Integer> versions() {
        return Map.of("PAR-01", 2, "PAR-02", 3, "PAR-03", 4,
                "PAR-04", 5, "PAR-05", 6, "PAR-13", 7);
    }

    private static Map<String, Integer> coins() {
        return Map.of("mandatory", 100, "optional", 50);
    }
}
