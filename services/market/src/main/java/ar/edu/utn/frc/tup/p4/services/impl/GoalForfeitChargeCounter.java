package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Counts the forfeit charges written for a goal (GitHub #374): the
 * {@code COLLECTIVE_PURCHASE_CONFIRM_REQUESTED} outbox rows of the goal
 * whose payload carries {@code settlement = GOAL_FORFEITED}.
 *
 * <p>The charges a goal requested while {@code SETTLING} are
 * {@code GOAL_REACHED} and are not counted, so a goal that failed after a
 * rejected settlement starts its forfeit retries from zero. A recovery
 * resend reuses its row and is not counted either. A row whose payload
 * cannot be read is counted, so the cap still ends the retries.</p>
 */
@Component
@RequiredArgsConstructor
public class GoalForfeitChargeCounter {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalForfeitChargeCounter.class);

    /**
     * Reads the goal's charge commands.
     */
    private final OutboxEventRepository outboxEventRepository;

    /**
     * Reads the {@code settlement} of each command's envelope.
     */
    private final ObjectMapper objectMapper;

    /**
     * Counts the forfeit charges written for the goal so far.
     *
     * @param goal the locked goal
     * @return the number of {@code GOAL_FORFEITED} charges requested
     */
    public int forfeitChargesOf(GoalEntity goal) {
        return (int) outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                        OutboxEventEntity.AGGREGATE_GOAL, goal.getId(),
                        OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)
                .stream()
                .filter(this::isForfeit)
                .count();
    }

    /**
     * Tells whether the command is a forfeit charge.
     *
     * @param row one charge command of the goal
     * @return {@code true} for {@code GOAL_FORFEITED} or an unreadable payload
     */
    private boolean isForfeit(OutboxEventEntity row) {
        try {
            String settlement = objectMapper.readTree(row.getPayload()).path("payload").path("settlement").asText();
            return GoalSettlementType.GOAL_FORFEITED.name().equals(settlement);
        } catch (JsonProcessingException unreadable) {
            LOGGER.warn("Unreadable collective charge payload, counted as a forfeit charge: outboxId={}",
                    row.getId());
            return true;
        }
    }
}
