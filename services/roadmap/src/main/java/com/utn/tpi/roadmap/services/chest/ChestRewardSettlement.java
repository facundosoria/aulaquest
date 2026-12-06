package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardCredit;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardRejectedException;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardUnavailableException;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Acredita el premio de un intento ganado, fuera de toda transacción. La usan el pedido
 * del alumno y el job de reintentos: Accounting es idempotente por intento, así que
 * coincidir no duplica monedas. Si no hay confirmación, el premio sigue pendiente.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
@Slf4j
public class ChestRewardSettlement {

    /** Crédito en Accounting. */
    private final ChestRewardClient rewards;

    /** Registro del resultado. */
    private final ChestAttemptStore store;

    /**
     * Intenta acreditar el premio.
     * @param attempt intento ganado con el premio pendiente
     * @return el intento con el resultado del crédito
     */
    public ChestAttemptEntity settle(ChestAttemptEntity attempt) {
        try {
            return store.confirm(attempt.getId(), rewards.credit(creditOf(attempt)));
        } catch (ChestRewardRejectedException rejected) {
            log.error("Accounting rechazó el premio del intento {} ({}): {}", attempt.getId(), rejected.errorCode(),
                    rejected.getMessage());
            return store.fail(attempt.getId());
        } catch (ChestRewardUnavailableException unavailable) {
            log.warn("El premio del intento {} queda pendiente: {}", attempt.getId(), unavailable.getMessage());
            return attempt;
        }
    }

    private static ChestRewardCredit creditOf(ChestAttemptEntity attempt) {
        return new ChestRewardCredit(attempt.getOrganizationId(), attempt.getCourseCohortId(), attempt.getStudentId(),
                attempt.getId(), attempt.getRewardAmount());
    }
}
