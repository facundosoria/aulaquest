package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrderNotCancellableExceptionTest {

    @Test
    @DisplayName("Constructor with orderId and status sets message, fields and constant CODE")
    void constructorWithOrderIdAndStatusSetsFields() {
        OrderNotCancellableException exception = new OrderNotCancellableException(42L, OrderStatus.ITEM_PROVISIONED);

        assertThat(exception)
                .isInstanceOf(RuntimeException.class)
                .hasMessage("La orden 42 no puede cancelarse porque su estado actual es ITEM_PROVISIONED.");
        assertThat(exception.getOrderId()).isEqualTo(42L);
        assertThat(exception.getOrderStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(exception.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        assertThat(OrderNotCancellableException.CODE).isEqualTo("ORDER_NOT_CANCELLABLE");
    }

    @Test
    @DisplayName("Constructor with message sets message and leaves fields null")
    void constructorWithMessageSetsMessageOnly() {
        String msg = "Custom message";
        OrderNotCancellableException exception = new OrderNotCancellableException(msg);

        assertThat(exception)
                .isInstanceOf(RuntimeException.class)
                .hasMessage(msg);
        assertThat(exception.getOrderId()).isNull();
        assertThat(exception.getOrderStatus()).isNull();
        assertThat(exception.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("Constructor with message and cause sets message, cause and leaves fields null")
    void constructorWithMessageAndCauseSetsFields() {
        String msg = "Conflict message";
        RuntimeException cause = new RuntimeException("root cause");
        OrderNotCancellableException exception = new OrderNotCancellableException(msg, cause);

        assertThat(exception)
                .isInstanceOf(RuntimeException.class)
                .hasMessage(msg)
                .hasCause(cause);
        assertThat(exception.getOrderId()).isNull();
        assertThat(exception.getOrderStatus()).isNull();
        assertThat(exception.getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }
}
