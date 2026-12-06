package com.utn.tpi.roadmap.clients.accounting;

/**
 * Puerto para acreditar en Accounting las monedas del minijuego del cofre
 * (tpi-accounting#417). Quien lo usa decide el monto: Accounting acredita lo que
 * recibe. Es idempotente por {@code attemptId}, así que un reintento con los
 * mismos datos nunca duplica el premio.
 */
@SuppressWarnings("PMD.CommentSize")
@FunctionalInterface
public interface ChestRewardClient {

    /**
     * Acredita el premio de un intento ganado.
     * @param credit organización, cohorte, alumno, intento y monto
     * @return el asiento creado, o el original si ya estaba acreditado
     * @throws ChestRewardRejectedException si Accounting lo rechazó de forma definitiva
     * @throws ChestRewardUnavailableException si no se sabe si acreditó: hay que reintentar
     */
    ChestRewardReceipt credit(ChestRewardCredit credit);
}
