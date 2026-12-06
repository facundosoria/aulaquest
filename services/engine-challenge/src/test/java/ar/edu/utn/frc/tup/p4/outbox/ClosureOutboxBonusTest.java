package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptReversalEventAssembler;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentStreakClaimRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The recorded CHALLENGE_COMPLETED payload carries the bonuses the attempt claimed (#607). */
class ClosureOutboxBonusTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private final OutboxEventRepository outboxEvents = mock(OutboxEventRepository.class);
    private final StudentStreakClaimRepository claims = mock(StudentStreakClaimRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private AttemptClosureOutbox outbox;

    @BeforeEach
    void setUp() {
        when(outboxEvents.insertClosureIfAbsent(any())).thenReturn(1);
        outbox = new AttemptClosureOutbox(outboxEvents,
                new AttemptClosureEventAssembler(new AttemptRewardRules(), Clock.systemUTC()), mapper,
                mock(ChallengeVersionRepository.class), mock(ChallengeRepository.class), Clock.systemUTC(),
                new AttemptReversalEventAssembler(mapper, Clock.systemUTC()));
        outbox.setStreakClaims(claims);
    }

    private static AttemptEntity attempt() {
        return AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).effectiveRetries(0)
                .id(ATTEMPT_ID).studentId(STUDENT_ID).courseId(COURSE_ID).category(ChallengeCategory.NORMAL)
                .attemptNumber(1).coins(new BigDecimal("214.00")).experience(251)
                .startedAt(LocalDateTime.of(2026, 11, 22, 9, 0))
                .completedAt(LocalDateTime.of(2026, 11, 22, 9, 30)).build();
    }

    private static StudentStreakClaimEntity claim(String type, int coins, int xp) {
        return StudentStreakClaimEntity.builder().id(UUID.randomUUID()).courseCohortId(COURSE_ID)
                .userId(STUDENT_ID).attemptId(ATTEMPT_ID).type(type).claimDate(LocalDate.of(2026, 11, 22))
                .streakLength(1).bonusCoins(coins).bonusXp(xp).build();
    }

    private JsonNode recordedResources(AttemptEntity attempt) {
        ChallengeEntity challenge = ChallengeEntity.builder().id(UUID.randomUUID()).type(ChallengeType.THEORETICAL)
                .build();
        AttemptResultEntity result = AttemptResultEntity.builder().status(AcademicResultStatus.PASSED)
                .score(new BigDecimal("90")).build();
        outbox.saveCompletedClosure(attempt, null, challenge, result);
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(outboxEvents).insertClosureIfAbsent(captor.capture());
        return mapper.readTree(captor.getValue().getPayload()).get("payload").get("resources");
    }

    @Test
    void theClaimedDailyGoalTravelsInTheRecordedEvent() {
        when(claims.findByAttemptId(ATTEMPT_ID)).thenReturn(List.of(claim("DAILY_GOAL", 114, 1)));

        JsonNode bonuses = recordedResources(attempt()).get("bonuses");

        assertThat(bonuses).hasSize(1);
        assertThat(bonuses.get(0).get("type").asString()).isEqualTo("DAILY_GOAL");
        assertThat(bonuses.get(0).get("coins").decimalValue()).isEqualByComparingTo("114");
        assertThat(bonuses.get(0).get("xp").asInt()).isEqualTo(1);
    }

    @Test
    void theRecordedTotalsAreStillTheAttemptTotals() {
        when(claims.findByAttemptId(ATTEMPT_ID)).thenReturn(List.of(claim("DAILY_GOAL", 114, 1)));

        JsonNode resources = recordedResources(attempt());

        assertThat(resources.get("coins").decimalValue()).isEqualByComparingTo("214.00");
        assertThat(resources.get("xp").asInt()).isEqualTo(251);
    }

    @Test
    void everyClaimOfTheAttemptIsRecorded() {
        when(claims.findByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                claim("DAILY_GOAL", 100, 50), claim("DAILY_STREAK", 40, 20), claim("CHALLENGE_STREAK", 10, 5)));

        JsonNode bonuses = recordedResources(attempt()).get("bonuses");

        assertThat(bonuses).hasSize(3);
        assertThat(bonuses.get(2).get("type").asString()).isEqualTo("CHALLENGE_STREAK");
    }

    @Test
    void anAttemptWithoutClaimsRecordsAnEmptyList() {
        when(claims.findByAttemptId(ATTEMPT_ID)).thenReturn(List.of());

        JsonNode bonuses = recordedResources(attempt()).get("bonuses");

        assertThat(bonuses.isArray()).isTrue();
        assertThat(bonuses).isEmpty();
    }

    @Test
    void anEmptyClaimIsNotRecorded() {
        when(claims.findByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                claim("DAILY_GOAL", 0, 0), claim("CHALLENGE_STREAK", 10, 5)));

        JsonNode bonuses = recordedResources(attempt()).get("bonuses");

        assertThat(bonuses).hasSize(1);
        assertThat(bonuses.get(0).get("type").asString()).isEqualTo("CHALLENGE_STREAK");
    }

    @Test
    void withoutTheClaimRepositoryTheEventStillRecordsWithNoBonuses() {
        outbox.setStreakClaims(null);

        JsonNode bonuses = recordedResources(attempt()).get("bonuses");

        assertThat(bonuses).isEmpty();
        verify(claims, never()).findByAttemptId(any());
    }

    @Test
    void anAttemptWithoutIdentityDoesNotQueryClaims() {
        AttemptEntity attempt = attempt();
        attempt.setId(null);

        JsonNode bonuses = recordedResources(attempt).get("bonuses");

        assertThat(bonuses).isEmpty();
        verify(claims, never()).findByAttemptId(any());
    }

    @Test
    void anAbortedClosureNeverQueriesClaims() {
        outbox.saveAbortedClosure(attempt(), "ABANDONED");

        verify(claims, never()).findByAttemptId(any());
    }
}
