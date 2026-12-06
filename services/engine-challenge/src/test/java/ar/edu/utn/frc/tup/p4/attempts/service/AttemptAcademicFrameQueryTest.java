package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test suite verifying AttemptAcademicFrameQuery resolution logic.
 *
 * <p>Covers configured experience maximum paths, historical fallback
 * with frozen snapshots, snapshot decoding exceptions, score scales,
 * and threshold inclusivity flag behavior.
 */
@ExtendWith(MockitoExtension.class)
class AttemptAcademicFrameQueryTest {

    @Mock
    private AttemptOutcomeCalculator calculator;

    @Mock
    private RewardSnapshotReader snapshots;

    private AttemptAcademicFrameQuery query;

    @BeforeEach
    void setUp() {
        query = new AttemptAcademicFrameQuery(calculator, snapshots);
    }

    @Test
    @DisplayName("Should return configured experience when version uses configured maximum and xp is defined")
    void shouldReturnConfiguredExperienceWhenConfiguredAndXpPresent() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .approvalThreshold(80)
                .xp(1500)
                .maxScore(100)
                .thresholdInclusive(true)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(version.getId())
                .build();

        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        when(calculator.usesConfiguredExperienceMaximum(version)).thenReturn(true);
        when(calculator.scoreScale(settings)).thenReturn(100);

        AttemptAcademicFrameQuery.Frame frame = query.of(attempt, version);

        assertThat(frame).isNotNull();
        assertThat(frame.maxExperience()).isEqualTo(1500);
        assertThat(frame.approvalThreshold()).isEqualTo(80);
        assertThat(frame.maxScore()).isEqualTo(100);
        assertThat(frame.thresholdInclusive()).isTrue();

        verify(calculator).usesConfiguredExperienceMaximum(version);
        verifyNoInteractions(snapshots);
    }

    @Test
    @DisplayName("Should fall back to calculator experience when usesConfigured is false")
    void shouldFallBackToCalculatorWhenConfiguredIsFalse() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .approvalThreshold(60)
                .xp(500)
                .maxScore(10)
                .thresholdInclusive(false)
                .build();

        String snapshotJson = "{\"frozen\":\"params\"}";
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(version.getId())
                .rewardParametersSnapshot(snapshotJson)
                .build();

        AttemptRewardParametersSnapshot decodedParams = mock(AttemptRewardParametersSnapshot.class);
        ChallengeSettings settings = AcademicVersions.definition(version).settings();

        when(calculator.usesConfiguredExperienceMaximum(version)).thenReturn(false);
        when(snapshots.decode(snapshotJson)).thenReturn(decodedParams);
        when(calculator.experienceMaximum(eq(attempt), eq(version), eq(settings), eq(decodedParams)))
                .thenReturn(750);
        when(calculator.scoreScale(settings)).thenReturn(10);

        AttemptAcademicFrameQuery.Frame frame = query.of(attempt, version);

        assertThat(frame).isNotNull();
        assertThat(frame.maxExperience()).isEqualTo(750);
        assertThat(frame.approvalThreshold()).isEqualTo(60);
        assertThat(frame.maxScore()).isEqualTo(10);
        assertThat(frame.thresholdInclusive()).isTrue();

        verify(snapshots).decode(snapshotJson);
        verify(calculator).experienceMaximum(attempt, version, settings, decodedParams);
    }

    @Test
    @DisplayName("Should fall back to calculator experience when usesConfigured is true but xp is null")
    void shouldFallBackToCalculatorWhenConfiguredIsTrueButXpIsNull() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .approvalThreshold(70)
                .xp(null)
                .maxScore(100)
                .thresholdInclusive(null)
                .build();

        String snapshotJson = "{\"frozen\":\"data\"}";
        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(version.getId())
                .rewardParametersSnapshot(snapshotJson)
                .build();

        AttemptRewardParametersSnapshot decodedParams = mock(AttemptRewardParametersSnapshot.class);
        ChallengeSettings settings = AcademicVersions.definition(version).settings();

        when(calculator.usesConfiguredExperienceMaximum(version)).thenReturn(true);
        when(snapshots.decode(snapshotJson)).thenReturn(decodedParams);
        when(calculator.experienceMaximum(eq(attempt), eq(version), eq(settings), eq(decodedParams)))
                .thenReturn(300);
        when(calculator.scoreScale(settings)).thenReturn(100);

        AttemptAcademicFrameQuery.Frame frame = query.of(attempt, version);

        assertThat(frame).isNotNull();
        assertThat(frame.maxExperience()).isEqualTo(300);
        assertThat(frame.approvalThreshold()).isEqualTo(70);
        assertThat(frame.maxScore()).isEqualTo(100);
        assertThat(frame.thresholdInclusive()).isTrue();
    }

    @Test
    @DisplayName("Should return null maxExperience when snapshot reader throws IllegalStateException")
    void shouldReturnNullMaxExperienceWhenSnapshotDecodingFails() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .approvalThreshold(null)
                .xp(null)
                .build();

        AttemptEntity attempt = AttemptEntity.builder()
                .id(UUID.randomUUID())
                .challengeVersionId(version.getId())
                .rewardParametersSnapshot(null)
                .build();

        when(calculator.usesConfiguredExperienceMaximum(version)).thenReturn(false);
        when(snapshots.decode(any())).thenThrow(new IllegalStateException("Snapshot missing"));
        when(calculator.scoreScale(any())).thenReturn(100);

        AttemptAcademicFrameQuery.Frame frame = query.of(attempt, version);

        assertThat(frame).isNotNull();
        assertThat(frame.maxExperience()).isNull();
        assertThat(frame.approvalThreshold()).isEqualTo(AttemptGradingPolicy.DEFAULT_APPROVAL_THRESHOLD);
        assertThat(frame.maxScore()).isEqualTo(100);
        assertThat(frame.thresholdInclusive()).isTrue();
    }
}
