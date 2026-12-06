package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Bounded retry of NO_CHAT results from committed closure events. */
@Component
@ConditionalOnProperty(prefix = "app.llm.motor", name = {"enabled", "no-chat-terminal-enabled"},
        havingValue = "true")
@RequiredArgsConstructor
@Slf4j
public class NoChatRecoveryJob {
    /** Maximum events visited in one scan. */
    private static final int BATCH_SIZE = 50;
    /** Committed closure event source. */
    private final LlmOutboxRepository outbox;
    /** Independent per-event transaction. */
    private final NoChatRecoveryService recovery;
    /** Rollout gates. */
    private final MotorAiProperties properties;
    /** Exclusive scan cursor, reset on wrap. */
    private String afterId = "";

    /** Scans one bounded batch; failures are retried after the cursor wraps. */
    @Scheduled(initialDelayString = "${app.llm.motor.no-chat-recovery-initial-delay:PT10S}",
            fixedDelayString = "${app.llm.motor.no-chat-recovery-interval:PT1M}")
    public synchronized void recover() {
        if (!properties.isEnabled() || !properties.isNoChatTerminalEnabled()) {
            return;
        }
        var batch = outbox.findByEventTypeAndAggregateIdGreaterThanOrderByAggregateIdAsc(
                AttemptClosedOutboxService.EVENT_TYPE, afterId, PageRequest.of(0, BATCH_SIZE));
        if (batch.isEmpty()) {
            afterId = "";
            return;
        }
        for (var event : batch) {
            try {
                recovery.recover(event.getId());
            } catch (RuntimeException failure) {
                log.warn("NO_CHAT recovery failed for attempt {}", event.getAggregateId(), failure);
            }
            afterId = event.getAggregateId();
        }
    }
}
