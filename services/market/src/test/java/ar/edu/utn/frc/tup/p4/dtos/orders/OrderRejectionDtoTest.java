package ar.edu.utn.frc.tup.p4.dtos.orders;

import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link OrderRejectionDto}.
 */
class OrderRejectionDtoTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidConstructorArguments")
    @DisplayName("Given an invalid reason/message pair, when the record is constructed, then it throws the expected exception")
    void constructorRejectsInvalidArguments(String caseName, OrderRejectionReason reason, String message,
                                             Class<? extends Throwable> expectedException) {
        assertThatThrownBy(() -> new OrderRejectionDto(reason, message)).isInstanceOf(expectedException);
    }

    private static Stream<Arguments> invalidConstructorArguments() {
        return Stream.of(
                Arguments.of("null reason", null, "some message", NullPointerException.class),
                Arguments.of("null message", OrderRejectionReason.PROVISION_FAILED, null, IllegalArgumentException.class),
                Arguments.of("blank message", OrderRejectionReason.PROVISION_FAILED, "   ", IllegalArgumentException.class)
        );
    }

    @Test
    @DisplayName("Given valid values, when the record is constructed, then its accessors round-trip both values")
    void validValuesRoundTripThroughAccessors() {
        OrderRejectionDto dto = new OrderRejectionDto(OrderRejectionReason.LIFE_CAP_REACHED, "message text");

        assertThat(dto.reason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
        assertThat(dto.message()).isEqualTo("message text");
    }
}
