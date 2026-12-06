package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.events.ContentPointsChanged;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeHistoryService;
import ar.edu.utn.frc.tup.p4.services.TenantJobOrganizations;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * QA H-01: aplica la ponderacion vigente a las versiones anteriores que la tenian pendiente por un intento
 * abierto, una vez que se cerro ({@link EarlierVersionWeighting}).
 *
 * <p>La marca vive en la fila del contenido: todas las replicas ven lo mismo y un reinicio no la pierde. Cada
 * version se procesa en su transaccion: un fallo deja la marca y se reintenta en la proxima vuelta. El
 * recalculo se encola como cualquier cambio de ponderacion (HU53), a nombre de quien la cambio.</p>
 */
@Service
@Slf4j
public class EarlierVersionPointsSync {

    /** Versiones por organizacion y vuelta. */
    private static final int BATCH_SIZE = 100;

    /** Por que se descarta una ponderacion aplazada. */
    private static final String DISCARDED_REASON = "la version vigente ya tiene esos puntajes, tiene otras "
            + "preguntas o usa bolsa: no hay ponderacion que aplicar";

    /** Las versiones y su marca. */
    private final ContentRepository contents;

    /** La ponderacion vigente llevada a cada version. */
    private final EarlierVersionWeighting weighting;

    /** Organizaciones con contenidos. */
    private final TenantJobOrganizations organizations;

    /** HU53: el recalculo se registra dentro de la transaccion. */
    private final ApplicationEventPublisher events;

    /** Auditoria de los puntajes antes y despues. */
    private final ChallengeHistoryService history;

    /** Reloj UTC. */
    private final Clock clock;

    /** Una transaccion por version. */
    private final TransactionTemplate transaction;

    /**
     * Arma el barrido con una transaccion independiente por version.
     * @param contentRepository versiones
     * @param earlierWeighting ponderacion vigente por version
     * @param tenants organizaciones
     * @param publisher eventos de la transaccion
     * @param historyService auditoria
     * @param appClock reloj
     * @param manager administrador transaccional
     */
    public EarlierVersionPointsSync(final ContentRepository contentRepository,
                                    final EarlierVersionWeighting earlierWeighting, final TenantJobOrganizations tenants,
                                    final ApplicationEventPublisher publisher, final ChallengeHistoryService historyService,
                                    final Clock appClock, final PlatformTransactionManager manager) {
        contents = contentRepository;
        weighting = earlierWeighting;
        organizations = tenants;
        events = publisher;
        history = historyService;
        clock = appClock;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Procesa, por organizacion, un lote de las versiones que ya no tienen intentos abiertos. */
    public void runBatch() {
        for (final UUID organizationId : organizations.findAll()) {
            for (final UUID id : contents.findPointsSyncDue(organizationId, PageRequest.of(0, BATCH_SIZE))) {
                try {
                    transaction.executeWithoutResult(status -> process(id));
                } catch (RuntimeException failure) {
                    log.error("QA H-01: no se pudo aplicar la ponderacion pendiente; se reintenta | contentId={}",
                            id, failure);
                }
            }
        }
    }

    /**
     * Aplica la ponderacion vigente a una version y le saca la marca. Bajo el bloqueo se vuelve a mirar:
     * un intento abierto en el medio la deja para la proxima vuelta.
     * @param contentId la version anterior
     */
    public void process(final UUID contentId) {
        final ContentEntity older = contents.lockById(contentId)
                .filter(found -> found.getDeletedAt() == null && found.getPointsSyncRequestedAt() != null)
                .orElse(null);
        if (older == null || weighting.hasOpenAttempt(contentId)) {
            return;
        }
        final String actor = older.getPointsSyncRequestedBy();
        // Sin nada que aplicar (ya la tiene, o la vigente tiene otras preguntas) la marca se saca igual,
        // pero queda dicho en el historial por que no hubo recalculo.
        final Map<Long, BigDecimal> points = weighting.latestPointsFor(older);
        final Map<String, ?> before = ChallengeHistoryService.snapshot(older);
        older.setPointsSyncRequestedBy(null);
        older.setPointsSyncRequestedAt(null);
        if (!points.isEmpty()) {
            EarlierVersionWeighting.apply(older, points);
            older.markEditedBy(actor);
            events.publishEvent(new ContentPointsChanged(contentId, actor, clock.instant()));
        }
        final ContentEntity saved = contents.save(older);
        if (points.isEmpty()) {
            history.record(saved, ChallengeOperation.EDIT_POINTS, actor, null,
                    Map.of("deferred_sync", true, "discarded", true, "reason", DISCARDED_REASON));
        } else {
            history.record(saved, ChallengeOperation.EDIT_POINTS, actor, null,
                    Map.of("before", before, "after", ChallengeHistoryService.snapshot(saved),
                            "deferred_sync", true));
        }
    }
}
