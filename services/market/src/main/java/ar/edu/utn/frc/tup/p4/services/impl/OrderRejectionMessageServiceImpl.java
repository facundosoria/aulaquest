package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.orders.OrderRejectionDto;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.services.OrderRejectionMessageService;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * Implementation of OrderRejectionMessageService.
 */
@Service
@NoArgsConstructor
public class OrderRejectionMessageServiceImpl implements OrderRejectionMessageService {

    /**
     * Student-facing message for a purchase rejected at the life cap.
     */
    private static final String LIFE_CAP_MESSAGE =
            "Ya alcanzaste el máximo de vidas permitido en este curso. No se te cobró nada.";

    /**
     * Student-facing message for a purchase rejected due to insufficient
     * coin balance.
     */
    private static final String INSUFFICIENT_FUNDS_MESSAGE = "No tenés monedas suficientes para esta compra.";

    /**
     * Student-facing message for any purchase rejected for a generic or
     * unrecognized reason.
     */
    private static final String PROVISION_FAILED_MESSAGE = "No pudimos completar la compra.";

    /**
     * Student-facing message when AI credits are unavailable (ai-credits-market T4).
     */
    private static final String AI_CREDITS_UNAVAILABLE_MESSAGE =
            "Los créditos de IA no están disponibles en este momento. No se te cobró nada.";

    /**
     * Provisional student-facing message when the student's account is not
     * found in Accounting.
     */
    private static final String ACCOUNT_NOT_FOUND_MESSAGE = "No se encontró tu cuenta de monedas.";

    /**
     * Provisional student-facing message when the student's account is
     * inactive in Accounting.
     */
    private static final String ACCOUNT_INACTIVE_MESSAGE = "Tu cuenta de monedas se encuentra inactiva.";

    /**
     * Provisional student-facing message when a hold already exists for this
     * order.
     */
    private static final String HOLD_ALREADY_EXISTS_MESSAGE =
            "Ya existe una reserva de saldo activa para esta compra.";

    /**
     * Provisional student-facing message when the hold is not found.
     */
    private static final String HOLD_NOT_FOUND_MESSAGE =
            "No se encontró la reserva de saldo asociada a la compra.";

    /**
     * Provisional student-facing message when the hold is in an invalid state.
     */
    private static final String INVALID_HOLD_STATE_MESSAGE =
            "El estado de la reserva de saldo no permite concretar la compra.";

    /**
     * Provisional student-facing message when the requested amount is invalid.
     */
    private static final String INVALID_AMOUNT_MESSAGE =
            "El monto solicitado para la reserva de monedas es inválido.";

    /**
     * Provisional student-facing message when the order type is invalid.
     */
    private static final String INVALID_ORDER_TYPE_MESSAGE =
            "El tipo de orden no es compatible con la reserva de monedas.";

    /**
     * Provisional student-facing message when the hold TTL is invalid.
     */
    public static final String INVALID_TTL_MESSAGE =
            "El tiempo de vigencia de la reserva de monedas es inválido.";

    /**
     * Provisional student-facing message when the command is malformed.
     */
    private static final String MALFORMED_COMMAND_MESSAGE =
            "La solicitud enviada contiene datos con formato incorrecto.";

    /**
     * {@inheritDoc}
     */
    @Override
    public OrderRejectionDto resolve(OrderRejectionReason reason) {
        Objects.requireNonNull(reason, "reason must not be null");
        String message = switch (reason) {
            case LIFE_CAP_REACHED -> LIFE_CAP_MESSAGE;
            case INSUFFICIENT_FUNDS -> INSUFFICIENT_FUNDS_MESSAGE;
            case ACCOUNT_NOT_FOUND -> ACCOUNT_NOT_FOUND_MESSAGE;
            case ACCOUNT_INACTIVE -> ACCOUNT_INACTIVE_MESSAGE;
            case HOLD_ALREADY_EXISTS -> HOLD_ALREADY_EXISTS_MESSAGE;
            case HOLD_NOT_FOUND -> HOLD_NOT_FOUND_MESSAGE;
            case INVALID_HOLD_STATE -> INVALID_HOLD_STATE_MESSAGE;
            case INVALID_AMOUNT -> INVALID_AMOUNT_MESSAGE;
            case INVALID_ORDER_TYPE -> INVALID_ORDER_TYPE_MESSAGE;
            case INVALID_TTL -> INVALID_TTL_MESSAGE;
            case MALFORMED_COMMAND -> MALFORMED_COMMAND_MESSAGE;
            case PROVISION_FAILED -> PROVISION_FAILED_MESSAGE;
            case AI_CREDITS_UNAVAILABLE -> AI_CREDITS_UNAVAILABLE_MESSAGE;
        };
        return new OrderRejectionDto(reason, message);
    }
}
