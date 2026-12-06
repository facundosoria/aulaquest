package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.services.LlmGradingRecoveryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Bounded in-process recovery tick.
 *
 * <p>It only claims due actions and hands each one to a handler. It never dispatches a
 * model call by itself, so a missing or failing handler leaves the action for the next
 * eligible tick instead of creating a second scheduler on the peer side.
 */
@Component
@Slf4j
@ConditionalOnProperty(name = "app.engine.grading.recovery.enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingRecoveryJob {

    /** Durable claim source. */
    private final LlmGradingRecoveryService recovery;
    /** Optional handler; absent while the peer adapter does not exist. */
    private final org.springframework.beans.factory.ObjectProvider<GradingRecoveryHandler> handler;
    /** Deployment time source. */
    private final Clock clock;
    /** Hard batch bound for one tick. */
    @Value("${app.engine.grading.recovery.batch-size:20}")
    private int batchSize;

    /** Claims due actions and delegates only when a handler is configured. */
    @Scheduled(fixedDelayString = "${app.engine.grading.recovery.interval-ms:5000}")
    public void tick() {
        var due = recovery.claimDue(Instant.now(clock), batchSize);
        if (due.isEmpty()) {
            return;
        }
        var available = handler.getIfAvailable();
        if (available == null) {
            return;
        }
        for (var claim : due) {
            try {
                available.handle(claim);
            } catch (RuntimeException failure) {
                log.warn("Grading recovery deferred for inference {} ({})", claim.inferenceId(),
                        failure.getClass().getSimpleName());
            }
        }
    }
}
