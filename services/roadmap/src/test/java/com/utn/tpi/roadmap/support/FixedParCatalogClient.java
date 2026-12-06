package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.backoffice.ParBaseXp;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParLives;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Doble fijo de los parámetros PAR para escenarios BDD (HU-38).
 * Solo la curva PAR-09 es configurable; PAR-01 y PAR-12 responden como
 * Backoffice caído, igual que el cliente real sin red en los tests.
 */
public final class FixedParCatalogClient implements ParCatalogClient {

    /** Curva vigente del escenario. */
    private final AtomicReference<List<ParLevel>> curve = new AtomicReference<>(List.of(new ParLevel(1, 0)));

    @Override
    public ParBaseXp baseXp() {
        throw new ParUnavailableException("PAR-01 no se usa en los escenarios BDD");
    }

    @Override
    public java.util.Map<String, Integer> difficultyXp() {
        throw new ParUnavailableException("PAR-01 no se usa en los escenarios BDD");
    }

    @Override
    public List<ParLevel> levelCurve() {
        return curve.get();
    }

    @Override
    public ParLives lives() {
        throw new ParUnavailableException("PAR-12 no se usa en los escenarios BDD");
    }

    @Override
    public void invalidate(java.util.UUID organizationId, String paramKey) {
        // Sin caché: la curva la fija cada escenario.
    }

    /**
     * Fija la curva PAR-09 del escenario.
     * @param levels niveles en orden de curva
     */
    public void setCurve(List<ParLevel> levels) {
        curve.set(List.copyOf(levels));
    }
}
