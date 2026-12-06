package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.orders.OrderRejectionDto;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRejectionMessageServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link OrderRejectionMessageServiceImpl}.
 */
class OrderRejectionMessageServiceImplTest {

    private final OrderRejectionMessageService service = new OrderRejectionMessageServiceImpl();

    @Test
    @DisplayName("Given LIFE_CAP_REACHED, when resolved, then the message is the frozen cap literal")
    void resolvesLifeCapReachedToItsFrozenLiteral() {
        OrderRejectionDto dto = service.resolve(OrderRejectionReason.LIFE_CAP_REACHED);

        assertThat(dto.reason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
        assertThat(dto.message()).isEqualTo("Ya alcanzaste el máximo de vidas permitido en este curso. No se te cobró nada.");
    }

    @Test
    @DisplayName("Given INSUFFICIENT_FUNDS, when resolved, then the message is the frozen funds literal")
    void resolvesInsufficientFundsToItsFrozenLiteral() {
        OrderRejectionDto dto = service.resolve(OrderRejectionReason.INSUFFICIENT_FUNDS);

        assertThat(dto.reason()).isEqualTo(OrderRejectionReason.INSUFFICIENT_FUNDS);
        assertThat(dto.message()).isEqualTo("No tenés monedas suficientes para esta compra.");
    }

    @Test
    @DisplayName("Given PROVISION_FAILED (the US-142 fallback path), when resolved, then the message is the frozen generic literal")
    void resolvesProvisionFailedToItsFrozenLiteral() {
        OrderRejectionDto dto = service.resolve(OrderRejectionReason.PROVISION_FAILED);

        assertThat(dto.reason()).isEqualTo(OrderRejectionReason.PROVISION_FAILED);
        assertThat(dto.message()).isEqualTo("No pudimos completar la compra.");
    }

    @Test
    @DisplayName("Given INVALID_TTL, when resolved, then the message matches INVALID_TTL_MESSAGE")
    void resolvesInvalidTtlToItsFrozenLiteralOnBothFlows() {
        OrderRejectionDto dto = service.resolve(OrderRejectionReason.INVALID_TTL);

        assertThat(dto.reason()).isEqualTo(OrderRejectionReason.INVALID_TTL);
        assertThat(dto.message()).isEqualTo(OrderRejectionMessageServiceImpl.INVALID_TTL_MESSAGE);
        assertThat(dto.message()).isEqualTo("El tiempo de vigencia de la reserva de monedas es inválido.");
    }

    @ParameterizedTest(name = "reason {0} resolves to expected non-blank message")
    @EnumSource(value = OrderRejectionReason.class, names = {
            "ACCOUNT_NOT_FOUND", "ACCOUNT_INACTIVE", "HOLD_ALREADY_EXISTS",
            "HOLD_NOT_FOUND", "INVALID_HOLD_STATE", "INVALID_AMOUNT",
            "INVALID_ORDER_TYPE", "INVALID_TTL", "MALFORMED_COMMAND"
    })
    @DisplayName("Given the 9 Accounting reasons, when resolved, then reason matches and message is non-blank")
    void resolvesAccountingReasonsToValidDtos(OrderRejectionReason reason) {
        OrderRejectionDto dto = service.resolve(reason);
        assertThat(dto.reason()).isEqualTo(reason);
        assertThat(dto.message()).isNotBlank();
    }

    @Test
    @DisplayName("Given all twelve reasons, when each is resolved, then the twelve messages are pairwise distinct")
    void resolvesAllReasonsToPairwiseDistinctMessages() {
        List<String> messages = Arrays.stream(OrderRejectionReason.values())
                .map(service::resolve)
                .map(OrderRejectionDto::message)
                .toList();

        assertThat(messages).doesNotHaveDuplicates().hasSize(OrderRejectionReason.values().length);
    }

    @Test
    @DisplayName("US-142 Scenario 3: the cap and funds messages are literally different (neither contains the other)")
    void capMessageIsNotDerivableFromFundsMessage() {
        String capMessage = service.resolve(OrderRejectionReason.LIFE_CAP_REACHED).message();
        String fundsMessage = service.resolve(OrderRejectionReason.INSUFFICIENT_FUNDS).message();

        assertThat(fundsMessage).doesNotContain(capMessage);
        assertThat(capMessage).doesNotContain(fundsMessage);
    }

    @Test
    @DisplayName("US-142 Scenario 2: a student at the cap is rejected without being charged")
    void studentAtCapIsRejectedWithoutBeingCharged() {
        OrderRejectionDto rejection = service.resolve(OrderRejectionReason.fromWireCode("MAX_LIVES_REACHED"));
        String fundsMessage = service.resolve(OrderRejectionReason.INSUFFICIENT_FUNDS).message();

        assertThat(rejection.reason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
        assertThat(rejection.message()).contains("No se te cobró nada").isNotEqualTo(fundsMessage);
    }

    @ParameterizedTest(name = "reason {0} resolves to a non-blank message")
    @EnumSource(OrderRejectionReason.class)
    @DisplayName("Given any reason, when resolved, then the message is not blank")
    void resolvesEveryReasonToNonBlankMessage(OrderRejectionReason reason) {
        assertThat(service.resolve(reason).message()).isNotBlank();
    }

    @Test
    @DisplayName("Given a null reason, when resolve is called, then it throws NullPointerException")
    void resolveNullReasonThrowsNullPointerException() {
        assertThatThrownBy(() -> service.resolve(null))
                .isInstanceOf(NullPointerException.class);
    }
}
