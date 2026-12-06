package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventAggregateType;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService;
import ar.edu.utn.frc.tup.p4.events.kafka.RetestFinishedPayload;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Tells the professor who asked for a retest batch that it finished, once per batch. The mark on the batch row and
 * the event of the outbox are one transaction, so a crash between them loses neither, and the mark is a conditional
 * update, so two instances that see the same batch finished queue one event. The organization of the event is the
 * one stored on the batch row.
 */
@Component
@ConditionalOnProperty(prefix = "app.regrade", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RetestFinishedAnnouncer {

    /** Persistence of the batches, where the announcement is marked. */
    private final RetestRepository retests;

    /** Durable queue of the platform events. */
    private final PlatformEventOutboxService outbox;

    /** Event type and destination of the platform events. */
    private final PlatformEventBusProperties properties;

    /** Time source for the mark. */
    private final Clock clock;

    /**
     * Announces a finished batch if nobody did before.
     * @param batch the open batch
     * @param summary its counts, which must say that it finished
     * @return true if this call queued the event
     */
    @Transactional
    public boolean announce(RetestBatch batch, RetestSummary summary) {
        if (!summary.finished() || !retests.markFinishedNotified(batch.batchId(), clock.instant())) {
            return false;
        }
        RetestFinishedPayload payload = new RetestFinishedPayload(batch.challengeId(), batch.batchId().toString(),
                batch.requestedBy(), summary.rising(), summary.falling(), summary.unchanged(), summary.failed(),
                summary.total());
        outbox.enqueue(properties.getRetestFinishedEventType(), batch.challengeId(),
                PlatformEventAggregateType.CHALLENGE, batch.organizationId(), payload);
        return true;
    }
}
