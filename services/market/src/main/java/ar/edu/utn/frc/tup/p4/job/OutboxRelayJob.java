package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.OutboxRelayTrigger;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Kafka-only scheduled fallback of the outbox relay (US-138 T07, design KD1,
 * KD6; GitHub #358 / Task #14241, design KD7). Since #14241 a committed
 * outbox row wakes the relay right away ({@code OutboxWriter}); this tick
 * only covers what that first run did not send, for example while the broker
 * was down or a row was in backoff. It never relays on the scheduler thread:
 * it asks {@link OutboxRelayTrigger} for a run, the same serialized path the
 * wake uses, so a tick and a woken run never overlap and the per-key order
 * holds. The runner swallows and logs any failure of a run. Registered only
 * under the {@code kafka} transport: the {@code mock} transport delivers
 * through {@code LoopbackDispatcher} instead (KD2), so no relay bean exists
 * and no Kafka connection is opened.
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class OutboxRelayJob {

    /**
     * Runner every relay run of the instance goes through.
     */
    private final OutboxRelayTrigger relayTrigger;

    /**
     * Builds the job with the relay runner.
     *
     * @param trigger runner every relay run goes through
     */
    public OutboxRelayJob(OutboxRelayTrigger trigger) {
        this.relayTrigger = trigger;
    }

    /**
     * Requests one relay run on a fixed delay. Requests coalesce with the
     * after-commit wakes, so a tick that finds a run already queued adds
     * nothing. The first tick waits one interval after startup instead of
     * firing with the scheduler: rows left pending by a restart still go out
     * then, and a test that pushes the interval away gets no stray tick.
     */
    @Scheduled(fixedDelayString = "${market.messaging.relay.interval-ms:2000}",
            initialDelayString = "${market.messaging.relay.interval-ms:2000}")
    public void relay() {
        relayTrigger.requestRun();
    }
}
