package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.time.Clock;

/** Requeues an unchanged hold command: Accounting replays its saved response. */
@Component
@RequiredArgsConstructor
public class AuctionSettlementCommandReplay {

    /** Original canonical envelopes, retained for settlement recovery. */
    private final OutboxEventRepository outbox;

    /** Application clock used for the new transport row. */
    private final Clock clock;

    /**
     * Requeues the original envelope in the step transaction. The same event id
     * preserves Accounting's hold response after a lost reply.
     * @param commandId original command identifier
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replay(UUID commandId) {
        OutboxEventEntity row = outbox.findById(commandId).orElseThrow(() ->
                new IllegalStateException("Original settlement command is missing: " + commandId));
        // A separate transport row prevents a stale relay acknowledgement from
        // consuming this retry. The canonical envelope id stays unchanged.
        OutboxEventEntity transport = OutboxEventEntity.builder().id(UUID.randomUUID())
                .organizationId(row.getOrganizationId()).aggregateType(row.getAggregateType()).aggregateId(row.getAggregateId())
                .messageKey(row.getMessageKey()).topic(row.getTopic()).eventType(row.getEventType())
                .payload(row.getPayload()).createdAt(clock.instant()).processed(false).build();
        outbox.save(transport);
    }
}
