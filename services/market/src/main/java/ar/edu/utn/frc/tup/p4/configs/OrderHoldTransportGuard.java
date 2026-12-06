package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * Fails the startup when {@code market.holds.orders.transport} cannot be
 * honoured: an unknown value, or a synchronous transport ({@code http} or
 * {@code mock}) for which no {@link OrderHoldSyncClient} bean was registered
 * (for example {@code http} with a {@code market.accounting.client} other than
 * {@code gateway} or {@code mock}). Without this check the purchase flow would
 * fall back to the Kafka saga without any warning.
 */
@Component
public class OrderHoldTransportGuard implements SmartInitializingSingleton {

    /**
     * Property naming the order hold transport.
     */
    static final String TRANSPORT_PROPERTY = "market.holds.orders.transport";

    /**
     * Transport that keeps the Kafka command/reply saga.
     */
    static final String KAFKA = "kafka";

    /**
     * Accepted values of {@link #TRANSPORT_PROPERTY}.
     */
    private static final List<String> ACCEPTED = List.of(KAFKA, "http", "mock");

    /**
     * Configured transport.
     */
    private final String transport;

    /**
     * Provider of the optional synchronous client.
     */
    private final ObjectProvider<OrderHoldSyncClient> syncClientProvider;

    /**
     * Builds the guard.
     *
     * @param configuredTransport value of {@code market.holds.orders.transport}
     * @param clientProvider provider of the optional synchronous client
     */
    public OrderHoldTransportGuard(
            @Value("${" + TRANSPORT_PROPERTY + ":" + KAFKA + "}") String configuredTransport,
            ObjectProvider<OrderHoldSyncClient> clientProvider) {
        this.transport = configuredTransport == null ? "" : configuredTransport.trim().toLowerCase(Locale.ROOT);
        this.syncClientProvider = clientProvider;
    }

    /**
     * Checks the transport once every singleton exists.
     *
     * @throws IllegalStateException when the transport is unknown or has no client
     */
    @Override
    public void afterSingletonsInstantiated() {
        if (!ACCEPTED.contains(transport)) {
            throw new IllegalStateException(TRANSPORT_PROPERTY + " must be one of " + ACCEPTED
                    + ", got '" + transport + "'");
        }
        if (!KAFKA.equals(transport) && syncClientProvider.getIfAvailable() == null) {
            throw new IllegalStateException(TRANSPORT_PROPERTY + "=" + transport
                    + " has no OrderHoldSyncClient bean; with http, market.accounting.client must be "
                    + "gateway or mock");
        }
    }
}
