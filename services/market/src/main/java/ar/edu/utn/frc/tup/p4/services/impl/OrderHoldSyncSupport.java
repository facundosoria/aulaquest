package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderHoldIdempotencyKeyGenerator;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Encapsulates resolution of the synchronous order hold client and its
 * idempotency key generator. Active bean regardless of transport; the sync
 * client is present only when {@code market.holds.orders.transport} is
 * configured to {@code http} or {@code mock}.
 */
@Component
@Getter
@RequiredArgsConstructor
public class OrderHoldSyncSupport {

    /**
     * Provider of the optional synchronous order hold client.
     */
    private final ObjectProvider<OrderHoldSyncClient> syncClientProvider;

    /**
     * Generator for deterministic idempotency keys.
     */
    private final OrderHoldIdempotencyKeyGenerator idempotencyKeyGenerator;

    /**
     * Returns the active {@link OrderHoldSyncClient} if present, or {@code null}
     * when the Kafka transport is active.
     *
     * @return synchronous client or {@code null}
     */
    public OrderHoldSyncClient getClient() {
        return syncClientProvider.getIfAvailable();
    }

    /**
     * Tells whether synchronous order hold transport (HTTP or mock) is active.
     *
     * @return {@code true} when a synchronous client bean is available
     */
    public boolean isSync() {
        return getClient() != null;
    }
}
