package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.GoalNotificationPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;

/**
 * Unit test for {@link OutboxGoalEventPublisher} (US-9479 T02 / Task-9560).
 */
@ExtendWith(MockitoExtension.class)
class OutboxGoalEventPublisherTest {

    private static final String TOPIC = "market.events";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private OutboxWriter outboxWriter;

    private OutboxGoalEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OutboxGoalEventPublisher(outboxWriter);
    }

    @Test
    @DisplayName("publish: delegates to OutboxWriter as a GOAL row with the goal id and course id as message key")
    void publish_shouldDelegateToOutboxWriterAsGoalRow() {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(UUID.randomUUID())
                .courseId(COURSE_ID)
                .title("Meta 1")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo")
                .targetAmount(500L)
                .confirmedAmount(0L)
                .closesAt(Instant.now())
                .professorId("prof-1")
                .recipientUserIds(List.of("student-1"))
                .build();
        EventEnvelope<GoalNotificationPayloadDto> envelope =
                EventEnvelope.of("COLLECTIVE_GOAL_PUBLISHED", "market-service", payload);

        publisher.publish(TOPIC, TestOrganizations.ORG_A, 42L, COURSE_ID, envelope);

        verify(outboxWriter).append(TOPIC,
                new OutboxRouting(OutboxEventEntity.AGGREGATE_GOAL, 42L, COURSE_ID, TestOrganizations.ORG_A), envelope);
    }
}
