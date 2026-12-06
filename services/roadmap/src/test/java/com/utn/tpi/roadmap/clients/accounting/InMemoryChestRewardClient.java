package com.utn.tpi.roadmap.clients.accounting;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Doble en memoria del crédito del cofre. Vive en {@code src/test} y solo se publica
 * con {@code app.clients.chest-reward.mode=stub}. Es idempotente por intento, como
 * Accounting, y cada test puede simular la caída o un rechazo definitivo.
 */
public final class InMemoryChestRewardClient implements ChestRewardClient {

    /** Comprobantes por intento. */
    private final Map<UUID, ChestRewardReceipt> receipts = new ConcurrentHashMap<>();

    /** Todas las llamadas recibidas, también las fallidas. */
    private final List<ChestRewardCredit> calls = new CopyOnWriteArrayList<>();

    /** Falla que devuelve cada llamada, si hay una simulada. */
    private final AtomicReference<RuntimeException> failure = new AtomicReference<>();

    @Override
    public ChestRewardReceipt credit(ChestRewardCredit credit) {
        calls.add(credit);
        RuntimeException simulated = failure.get();
        if (simulated != null) {
            throw simulated;
        }
        return receipts.computeIfAbsent(credit.attemptId(), attempt -> new ChestRewardReceipt(
                "ledger-" + attempt, credit.amount(), credit.amount().add(BigDecimal.TEN)));
    }

    /** Simula que Accounting no responde hasta el próximo {@link #recover()}. */
    public void goDown() {
        failure.set(new ChestRewardUnavailableException("Accounting no responde (doble)", null));
    }

    /**
     * Simula un rechazo definitivo.
     * @param errorCode código que informa Accounting
     */
    public void reject(String errorCode) {
        failure.set(new ChestRewardRejectedException("Rechazo del doble", errorCode, null));
    }

    /** Vuelve a responder con normalidad. */
    public void recover() {
        failure.set(null);
    }

    /**
     * Llamadas recibidas desde el último reset.
     * @return copia de las llamadas, en orden
     */
    public List<ChestRewardCredit> calls() {
        return List.copyOf(calls);
    }

    /**
     * Acreditaciones reales, sin contar reintentos.
     * @return cantidad de intentos acreditados
     */
    public int creditedAttempts() {
        return receipts.size();
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        receipts.clear();
        calls.clear();
        failure.set(null);
    }
}
