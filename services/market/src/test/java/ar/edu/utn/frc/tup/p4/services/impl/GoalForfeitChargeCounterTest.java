package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link GoalForfeitChargeCounter} (GitHub #374).
 */
@ExtendWith(MockitoExtension.class)
class GoalForfeitChargeCounterTest {

    private static final long GOAL_ID = 7L;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private GoalForfeitChargeCounter counter;

    private GoalEntity goal;

    @BeforeEach
    void setUp() {
        counter = new GoalForfeitChargeCounter(outboxEventRepository, new ObjectMapper());
        goal = GoalEntity.builder().id(GOAL_ID).build();
    }

    private static OutboxEventEntity row(String payload) {
        return OutboxEventEntity.builder()
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(GOAL_ID)
                .eventType(OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)
                .payload(payload)
                .build();
    }

    private static String envelope(String settlement) {
        return "{\"event_id\":\"e\",\"event_type\":\"COLLECTIVE_PURCHASE_CONFIRM_REQUESTED\","
                + "\"payload\":{\"order_id\":\"o\",\"settlement\":\"" + settlement + "\"}}";
    }

    private void givenRows(OutboxEventEntity... rows) {
        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(OutboxEventEntity.AGGREGATE_GOAL,
                GOAL_ID, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)).thenReturn(List.of(rows));
    }

    @Test
    @DisplayName("counts only the charges written as GOAL_FORFEITED, not the earlier GOAL_REACHED ones")
    void countsOnlyForfeitCharges() {
        givenRows(row(envelope("GOAL_REACHED")), row(envelope("GOAL_REACHED")),
                row(envelope("GOAL_FORFEITED")), row(envelope("GOAL_FORFEITED")));

        assertEquals(2, counter.forfeitChargesOf(goal));
    }

    @Test
    @DisplayName("a goal without charges has none")
    void noCharges() {
        givenRows();

        assertEquals(0, counter.forfeitChargesOf(goal));
    }

    @Test
    @DisplayName("a payload without settlement is not a forfeit charge")
    void payloadWithoutSettlementIsNotCounted() {
        givenRows(row("{}"), row(envelope("GOAL_FORFEITED")));

        assertEquals(1, counter.forfeitChargesOf(goal));
    }

    @Test
    @DisplayName("an unreadable payload counts as a forfeit charge, so the cap still ends the retries")
    void unreadablePayloadIsCounted() {
        givenRows(row("not json"));

        assertEquals(1, counter.forfeitChargesOf(goal));
    }
}
