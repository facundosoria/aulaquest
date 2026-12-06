package com.utn.tpi.roadmap.clients.accounting;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Pedido de acreditación. La organización viene explícita, y no del contexto,
 * porque el job de reintentos corre sin un pedido detrás.
 * @param organizationId organización guardada en el intento
 * @param courseCohortId cohorte del alumno
 * @param studentId alumno que ganó
 * @param attemptId intento, único en toda la plataforma
 * @param amount monedas a acreditar
 */
@SuppressWarnings("PMD.CommentSize")
public record ChestRewardCredit(UUID organizationId, UUID courseCohortId, UUID studentId, UUID attemptId,
                                BigDecimal amount) {
}
