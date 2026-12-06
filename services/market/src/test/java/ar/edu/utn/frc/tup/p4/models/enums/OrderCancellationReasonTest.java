package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class OrderCancellationReasonTest {

    @Test
    @DisplayName("values() includes the confirmation deadline reason in declaration order")
    void values_shouldContainAllSupportedReasons_inDeclarationOrder() {
        assertArrayEquals(
                new OrderCancellationReason[] {
                        OrderCancellationReason.ITEM_PROVISION_FAILED, OrderCancellationReason.HOLD_NOT_SETTLED,
                        OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED,
                        OrderCancellationReason.ITEM_CREDIT_FAILED,
                        OrderCancellationReason.CANCELLED_BY_STUDENT,
                        OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID
                },
                OrderCancellationReason.values());
    }
}
