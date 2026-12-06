package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.AuctionNoticeEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Kafka-transport {@link AuctionNoticeEventPublisher} implementation
 * (US-8395 / Task-11471). Writes to {@code outbox_events} inside the caller's
 * active transaction, as an {@code "AUCTION_NOTICE"} row with the caller's
 * message key (course id); delivery happens later through
 * {@code OutboxRelayJob}, which resends the same row, so a retry keeps the
 * {@code event_id}. Under the {@code mock} transport,
 * {@code MockAuctionNoticeEventPublisher} decorates this bean, so the same
 * outbox row is always written.
 */
@Component
@RequiredArgsConstructor
public class OutboxAuctionNoticeEventPublisher implements AuctionNoticeEventPublisher {

    /**
     * Outbox {@code aggregate_type} of the auction notices.
     */
    public static final String AGGREGATE_AUCTION_NOTICE = "AUCTION_NOTICE";

    /**
     * Shared writer serializing and persisting the outbox row.
     */
    private final OutboxWriter outboxWriter;

    /**
     * {@inheritDoc}
     */
    @Override
    public void publish(String topic, UUID organizationId, Long noticeId, String messageKey,
            EventEnvelope<?> envelope) {
        outboxWriter.append(topic, new OutboxRouting(AGGREGATE_AUCTION_NOTICE, noticeId, messageKey, organizationId),
                envelope);
    }
}
