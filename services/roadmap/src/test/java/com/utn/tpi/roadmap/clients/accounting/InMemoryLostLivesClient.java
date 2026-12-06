package com.utn.tpi.roadmap.clients.accounting;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Doble en memoria del lote de vidas perdidas de Accounting (HU-25, T-25.2).
 * Vive en {@code src/test} y solo se publica con {@code app.clients.lost-lives.mode=stub}.
 * Arranca sin cuentas: Accounting responde, pero no conoce a ningún alumno.
 * Cada test registra las que necesita y puede simular la caída.
 */
public final class InMemoryLostLivesClient implements LostLivesClient {

    /** Vidas perdidas por curso y alumno. */
    private final Map<UUID, Map<UUID, Integer>> lostLives = new ConcurrentHashMap<>();

    /** Si Accounting no responde. */
    private final AtomicBoolean unavailable = new AtomicBoolean();

    /** Llamadas recibidas, para verificar qué caminos consultan a Accounting. */
    private final AtomicInteger calls = new AtomicInteger();

    @Override
    public Map<UUID, Integer> lostLivesOf(UUID courseId) {
        calls.incrementAndGet();
        if (unavailable.get()) {
            throw new LostLivesUnavailableException("Accounting no responde (doble)", null);
        }
        return Map.copyOf(lostLives.getOrDefault(courseId, Map.of()));
    }

    /**
     * Registra las vidas perdidas de un alumno en un curso.
     * @param courseId curso
     * @param studentId alumno
     * @param total vidas perdidas históricas
     */
    public void register(UUID courseId, UUID studentId, int total) {
        lostLives.computeIfAbsent(courseId, course -> new ConcurrentHashMap<>()).put(studentId, total);
    }

    /**
     * Simula que Accounting no responde.
     * @param down true para que las próximas llamadas fallen
     */
    public void setUnavailable(boolean down) {
        unavailable.set(down);
    }

    /**
     * Llamadas recibidas desde el último reset.
     * @return cantidad de consultas del lote
     */
    public int calls() {
        return calls.get();
    }

    /** Deja el doble limpio para el siguiente escenario. */
    public void reset() {
        lostLives.clear();
        unavailable.set(false);
        calls.set(0);
    }
}
