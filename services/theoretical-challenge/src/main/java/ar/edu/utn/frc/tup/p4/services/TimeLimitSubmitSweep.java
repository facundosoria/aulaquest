package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.TimeLimitSubmitSweepSettings;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HU102: cierra los intentos con {@code on_time_limit = SUBMIT} que vencieron y siguen sin entrega
 * porque no llego {@code ATTEMPT_EXPIRED} (ver {@link TimeLimitSubmitSweepSettings}).
 *
 * <p>Cada uno revalida el plazo bajo bloqueo ({@link EvaluationService#expireOverdue}): se
 * congela lo guardado, se corrige con la hora del plazo de la apertura y no se publica
 * {@code ATTEMPT_FINALIZED}, porque el motor ya entrego (o acepta como repetida una entrega en el plazo
 * exacto). Si el evento llega despues, no cambia nada: el intento ya tiene evaluacion.</p>
 *
 * <p>Uno que falla no frena al resto del lote: queda para la proxima vuelta.</p>
 *
 * <p>INF-02: el lote avanza con un cursor por id y no por pagina. Los que fallan, o los que
 * {@code expireOverdue} rechaza y siguen entrando en la busqueda, quedan atras del cursor, y los
 * que se cierran no corren a los siguientes. Al llegar al final el cursor vuelve al principio y
 * los pendientes se reintentan. El cursor vive en memoria de cada replica: reiniciarla solo hace
 * que empiece de nuevo, y cada cierre se revalida bajo bloqueo, asi que dos replicas no se pisan.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TimeLimitSubmitSweep {

    /** Donde se buscan los intentos vencidos. */
    private final DraftAttemptRepository drafts;

    /** Cierre local con revalidacion del candidato bajo bloqueo (INT-03). */
    private final EvaluationService evaluations;

    /** El instante del barrido. */
    private final Clock clock;

    /** La espera al evento y el tamano del lote. */
    private final TimeLimitSubmitSweepSettings settings;

    /** The organizations whose persisted work is swept separately. */
    private final TenantJobOrganizations organizations;

    /** El menor id posible: arranca el cursor desde el principio. */
    static final UUID FIRST = new UUID(0L, 0L);

    /** Ultimo id visto por organizacion, para que un lote trabado no tape a los siguientes. */
    private final Map<UUID, UUID> cursors = new HashMap<>();

    /**
     * Cierra un lote de los intentos que vencieron hace mas de la espera sin entrega.
     *
     * @return cuantos intentos cerro
     */
    public int closeOverdue() {
        final Instant cutoff = clock.instant().minus(settings.grace());
        int closed = 0;
        final List<UUID> tenants = organizations.findAll();
        cursors.keySet().retainAll(new HashSet<>(tenants));
        for (final UUID organizationId : tenants) {
            final List<UUID> pending = drafts.findSubmitOverdue(organizationId, cutoff,
                    cursors.getOrDefault(organizationId, FIRST), PageRequest.of(0, settings.batchSize()));
            for (final UUID attemptId : pending) {
                try {
                    if (evaluations.expireOverdue(attemptId, cutoff)) {
                        closed++;
                        log.warn("[HU102] Intento SUBMIT cerrado sin ATTEMPT_EXPIRED del motor | attemptId={}", attemptId);
                    }
                } catch (RuntimeException ex) {
                    log.error("[HU102] No se pudo cerrar el intento vencido, queda para la proxima vuelta | attemptId={}",
                            attemptId, ex);
                }
            }
            // Un lote incompleto llego al final: la proxima vuelta empieza de nuevo y reintenta lo que quedo.
            cursors.put(organizationId, pending.size() < settings.batchSize() ? FIRST : pending.get(pending.size() - 1));
        }
        return closed;
    }
}
