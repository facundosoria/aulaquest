package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.CohortRoster;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Etapa 1 de la audiencia: cache corta del roster de cada cohorte, para no pedirle a Cursos los alumnos en cada
 * inicio de intento.
 *
 * <p>Solo guarda rosters obtenidos: una cohorte que no existe no se recuerda, asi que se vuelve a preguntar.
 * La clave incluye la organizacion. Es segura para hilos: el mapa es concurrente y cada entrada es inmutable.</p>
 */
final class CohortRosterCache {

    /** Las entradas, por cohorte y organizacion. */
    private final Map<Key, Entry> entries = new ConcurrentHashMap<>();

    /** El reloj de la aplicacion, para vencer las entradas. */
    private final Clock clock;

    /** Cuanto vale cada entrada. */
    private final Duration ttl;

    /**
     * Crea la cache.
     *
     * @param appClock el reloj de la aplicacion
     * @param lifetime cuanto vale cada roster; cero desactiva la cache
     */
    CohortRosterCache(final Clock appClock, final Duration lifetime) {
        this.clock = appClock;
        this.ttl = lifetime;
    }

    /**
     * El roster recordado, si todavia vale.
     *
     * @param key la cohorte de la organizacion
     * @return el roster, o vacio si no hay o ya vencio
     */
    Optional<CohortRoster> get(final Key key) {
        final Entry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(key, entry);
            return Optional.empty();
        }
        return Optional.of(entry.roster());
    }

    /**
     * Recuerda un roster recien obtenido, y descarta las entradas vencidas.
     *
     * @param key    la cohorte de la organizacion
     * @param roster el roster que respondio Cursos
     */
    void put(final Key key, final CohortRoster roster) {
        if (ttl.isZero()) {
            return;
        }
        final Instant now = clock.instant();
        entries.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        entries.put(key, new Entry(roster, now.plus(ttl)));
    }

    /**
     * La cohorte de una organizacion.
     *
     * @param organizationId la organizacion de quien consulta
     * @param cohortId       la cohorte
     */
    record Key(UUID organizationId, UUID cohortId) {
    }

    /**
     * Lo que se recuerda de una cohorte, y hasta cuando vale.
     *
     * @param roster    el roster que respondio Cursos
     * @param expiresAt el instante en que deja de valer
     */
    private record Entry(CohortRoster roster, Instant expiresAt) {
    }
}
