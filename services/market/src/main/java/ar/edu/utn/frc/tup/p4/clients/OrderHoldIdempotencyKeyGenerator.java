package ar.edu.utn.frc.tup.p4.clients;

import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * Derives deterministic {@code request_id} UUIDs for synchronous order
 * hold operations from the order ID and the operation type (create / confirm).
 * Retrying an operation for the same order yields the exact same request ID.
 */
@Component
@NoArgsConstructor
public class OrderHoldIdempotencyKeyGenerator {

    /**
     * Operation type for which an idempotency key is derived.
     */
    public enum Operation {
        /** Hold creation operation. */
        CREATE("create"),
        /** Hold confirmation operation. */
        CONFIRM("confirm");

        /** Raw key string used in the derivation name. */
        private final String key;

        Operation(String operationKey) {
            this.key = operationKey;
        }

        /**
         * Returns the raw key string.
         *
         * @return operation key
         */
        public String getKey() {
            return key;
        }
    }

    /**
     * Derives a deterministic request ID for an order ID and operation.
     *
     * @param orderId order UUID
     * @param operation operation type
     * @return name-based UUID
     */
    public UUID deriveRequestId(UUID orderId, Operation operation) {
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(operation, "operation must not be null");
        String name = "order-hold:" + operation.getKey() + ":" + orderId;
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Convenience method to derive a request ID for hold creation.
     *
     * @param orderId order UUID
     * @return name-based UUID
     */
    public UUID deriveCreateRequestId(UUID orderId) {
        return deriveRequestId(orderId, Operation.CREATE);
    }

    /**
     * Convenience method to derive a request ID for hold confirmation.
     *
     * @param orderId order UUID
     * @return name-based UUID
     */
    public UUID deriveConfirmRequestId(UUID orderId) {
        return deriveRequestId(orderId, Operation.CONFIRM);
    }
}
