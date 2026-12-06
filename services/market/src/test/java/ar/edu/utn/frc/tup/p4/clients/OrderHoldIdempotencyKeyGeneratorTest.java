package ar.edu.utn.frc.tup.p4.clients;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OrderHoldIdempotencyKeyGenerator: deterministic request_id derivation")
class OrderHoldIdempotencyKeyGeneratorTest {

    private OrderHoldIdempotencyKeyGenerator generator;

    @BeforeEach
    void setUp() {
        generator = new OrderHoldIdempotencyKeyGenerator();
    }

    @Test
    @DisplayName("Deriving request_id for the same order and operation is stable across multiple calls")
    void deriveRequestId_isDeterministicAndStable() {
        UUID orderId = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");

        UUID createKey1 = generator.deriveCreateRequestId(orderId);
        UUID createKey2 = generator.deriveCreateRequestId(orderId);
        UUID createKey3 = generator.deriveRequestId(orderId, OrderHoldIdempotencyKeyGenerator.Operation.CREATE);

        assertThat(createKey1)
                .isNotNull()
                .isEqualTo(createKey2)
                .isEqualTo(createKey3);

        UUID confirmKey1 = generator.deriveConfirmRequestId(orderId);
        UUID confirmKey2 = generator.deriveConfirmRequestId(orderId);
        UUID confirmKey3 = generator.deriveRequestId(orderId, OrderHoldIdempotencyKeyGenerator.Operation.CONFIRM);

        assertThat(confirmKey1)
                .isNotNull()
                .isEqualTo(confirmKey2)
                .isEqualTo(confirmKey3);
    }

    @Test
    @DisplayName("Create and confirm operations for the same order produce different request_ids")
    void deriveRequestId_differsByOperation() {
        UUID orderId = UUID.fromString("9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d");

        UUID createKey = generator.deriveCreateRequestId(orderId);
        UUID confirmKey = generator.deriveConfirmRequestId(orderId);

        assertThat(createKey).isNotEqualTo(confirmKey);
    }

    @Test
    @DisplayName("Different orders produce different request_ids for the same operation")
    void deriveRequestId_differsByOrderId() {
        UUID order1 = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID order2 = UUID.fromString("22222222-2222-2222-2222-222222222222");

        UUID key1 = generator.deriveCreateRequestId(order1);
        UUID key2 = generator.deriveCreateRequestId(order2);

        assertThat(key1).isNotEqualTo(key2);
    }

    @Test
    @DisplayName("Null arguments throw NullPointerException")
    void deriveRequestId_validatesNullArguments() {
        UUID orderId = UUID.randomUUID();

        assertThatThrownBy(() -> generator.deriveRequestId(null, OrderHoldIdempotencyKeyGenerator.Operation.CREATE))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("orderId");

        assertThatThrownBy(() -> generator.deriveRequestId(orderId, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("operation");

        assertThatThrownBy(() -> generator.deriveCreateRequestId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("orderId");

        assertThatThrownBy(() -> generator.deriveConfirmRequestId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("orderId");
    }
}
