package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.RetryPenaltyResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptXpPenaltySourceRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Arithmetic of the published retry penalty block over a breakdown split across criteria. */
class AttemptRetryPenaltyViewTest {

    @Test
    void theBaseXpIsTheExactSumOfFractionalRowsSoTheArithmeticChecksOut() {
        UUID attemptId = UUID.randomUUID();
        UUID failedId = UUID.randomUUID();
        AttemptXpPenaltySourceRepository sources = mock(AttemptXpPenaltySourceRepository.class);
        AttemptRepository attempts = mock(AttemptRepository.class);
        RewardSnapshotReader snapshots = mock(RewardSnapshotReader.class);
        when(snapshots.decode("snapshot")).thenReturn(new AttemptRewardParametersSnapshot(
                Map.of("easy", 1, "medium", 1, "hard", 1), Map.of("low", 1, "medium", 1, "high", 1), 0, 0,
                Map.of("PAR-01", 1, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1),
                Map.of("mandatory", 1, "optional", 1), 3, 0L, Map.of(),
                new XpPenaltySettings(true, 10, 15, 20, 70)));
        when(sources.findByAttemptIdOrderByKindAscPositionAsc(attemptId)).thenReturn(List.of(
                new AttemptXpPenaltySourceEntity(UUID.randomUUID(), attemptId,
                        AttemptXpPenaltySourceEntity.FAILED_ATTEMPT, failedId, "FAILED", false, null, 1)));
        when(attempts.findAllById(List.of(failedId))).thenReturn(List.of(
                AttemptEntity.builder().id(failedId).attemptNumber(1).build()));
        AttemptRetryPenaltyView view = new AttemptRetryPenaltyView(sources, attempts,
                mock(AttemptLifeDepletionRepository.class), snapshots, Clock.systemUTC());
        AttemptEntity attempt = AttemptEntity.builder().id(attemptId).category(ChallengeCategory.NORMAL)
                .xpPenaltySourcesFrozen(Boolean.TRUE).rewardParametersSnapshot("snapshot")
                .completedAt(LocalDateTime.now()).build();
        ExperienceBreakdown breakdown = new ExperienceBreakdown(225, List.of(
                new ExperienceBreakdown.Row("criterion-a", new BigDecimal("83.34")),
                new ExperienceBreakdown.Row("criterion-b", new BigDecimal("83.33")),
                new ExperienceBreakdown.Row("criterion-c", new BigDecimal("83.33"))),
                List.of(new ExperienceBreakdown.Modifier(ExperienceBreakdown.RETRY_PENALTY, null, null, null, -25,
                        null, null, null, 1, 10, false)));

        RetryPenaltyResponse block = view.of(attempt, breakdown);

        assertThat(block.baseXp()).isEqualTo(250);
        assertThat(block.penaltyXp()).isEqualTo(-25);
        assertThat(block.awardedXp()).isEqualTo(225);
        assertThat(block.appliedPercent()).isEqualTo(10);
    }
}
