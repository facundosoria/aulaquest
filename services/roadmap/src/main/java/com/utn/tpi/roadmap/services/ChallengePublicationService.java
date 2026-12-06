package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.services.recovery.RecoveryStartability;
import com.utn.tpi.roadmap.services.recovery.RecoveryTriggerEvents;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Mantiene {@code challenge_published}, el espejo del estado del desafío en el Motor: el evento
 * CHALLENGE_PUBLISHED, el gate y el barrido programado llegan al mismo cambio. Todo cambio es
 * compare-and-set sobre el nodo, el desafío observado y la organización, así que nunca marca un
 * desafío que el profesor acaba de cambiar; el evento perdido no deja un nodo trabado.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
@Service
public class ChallengePublicationService {

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Catálogo del Motor, la fuente del estado del desafío. */
    private final MotorCatalogClient motorCatalog;

    /** Pide evaluar la recuperación cuando el desafío queda iniciable. */
    private final RecoveryTriggerEvents recoveryEvents;

    /** Transacciones cortas de escritura: la consulta al Motor nunca retiene conexión. */
    private final TransactionTemplate writes;

    /** Transacciones de solo lectura. */
    private final TransactionTemplate reads;

    /** Reloj del sello de revisión. */
    private final Clock clock;

    /**
     * Servicio de reconciliación de la publicación.
     * @param nodeRepository nodos vigentes
     * @param catalog catálogo del Motor
     * @param recovery disparador de la recuperación
     * @param transactionManager abre las transacciones cortas
     * @param systemClock reloj del sello de revisión
     */
    public ChallengePublicationService(NodeRepository nodeRepository, MotorCatalogClient catalog,
                                       RecoveryTriggerEvents recovery,
                                       PlatformTransactionManager transactionManager, Clock systemClock) {
        this.nodes = nodeRepository;
        this.motorCatalog = catalog;
        this.recoveryEvents = recovery;
        this.writes = new TransactionTemplate(transactionManager);
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setReadOnly(true);
        this.clock = systemClock;
    }

    /**
     * El Motor publicó el desafío: marca como publicados los nodos de la organización actual que
     * lo apuntan. Idempotente: los ya publicados no se tocan, así que el evento repetido no cambia nada.
     * @param challengeId desafío publicado
     * @return cantidad de nodos marcados en esta llamada
     */
    public int markPublished(UUID challengeId) {
        UUID organizationId = OrganizationContext.requireCurrent();
        List<UUID> pending = reads.execute(status ->
                nodes.findUnpublishedIdsByChallengeForOrganization(challengeId, organizationId));
        int flipped = 0;
        for (UUID nodeId : Objects.requireNonNull(pending)) {
            if (flip(nodeId, challengeId, organizationId)) {
                flipped++;
            }
        }
        return flipped;
    }

    /**
     * Reconciliación del gate: un nodo encendido cuyo desafío figura sin publicar consulta al Motor,
     * por si se perdió el evento. Si el Motor no responde o el desafío sigue en borrador, no abre.
     * @param node nodo del gate, con su sección y roadmap cargados
     * @return true si el desafío está publicado (el nodo recibe el cambio en memoria)
     */
    public boolean confirmPublished(NodeEntity node) {
        if (node.isChallengePublished() || node.getChallengeId() == null) {
            return true;
        }
        UUID challengeId = node.getChallengeId();
        Optional<MotorChallengeDetail> detail;
        try {
            detail = motorCatalog.findChallenge(challengeId);
        } catch (ApiException e) {
            log.warn("El Motor no confirmó el estado del desafío {} del nodo {}: {}", challengeId, node.getId(),
                    e.getDetailMessageCode());
            return false;
        }
        if (detail.filter(MotorChallengeDetail::isPublished).isEmpty()) {
            return false;
        }
        UUID organizationId = node.getSection().getRoadmap().getOrganizationId();
        boolean published = flip(node.getId(), challengeId, organizationId)
                || alreadyPublished(node.getId(), challengeId);
        if (published) {
            node.setChallengePublished(true);
        }
        return published;
    }

    /**
     * Una pasada del barrido sobre la organización actual: reconsulta al Motor un lote de nodos sin
     * publicar, los menos revisados primero, y marca los que ya están publicados. Un fallo en un nodo
     * no corta al resto.
     * @param batchSize cantidad máxima de nodos a revisar
     * @return cantidad de nodos marcados como publicados
     */
    public int sweepCurrentOrganization(int batchSize) {
        UUID organizationId = OrganizationContext.requireCurrent();
        List<Object[]> batch = reads.execute(status ->
                nodes.findUnpublishedForSweep(organizationId, PageRequest.of(0, batchSize)));
        Map<UUID, Boolean> publishedByChallenge = new HashMap<>();
        List<UUID> checked = new ArrayList<>();
        int flipped = 0;
        int failures = 0;
        String firstCause = null;
        for (Object[] row : Objects.requireNonNull(batch)) {
            UUID nodeId = (UUID) row[0];
            UUID challengeId = (UUID) row[1];
            try {
                boolean published = publishedByChallenge.computeIfAbsent(challengeId, this::isPublishedInMotor);
                checked.add(nodeId);
                if (published && flip(nodeId, challengeId, organizationId)) {
                    flipped++;
                }
            } catch (RuntimeException failure) {
                // Sin sello: el nodo vuelve a entrar en el próximo barrido.
                failures++;
                firstCause = firstCause == null ? String.valueOf(failure.getMessage()) : firstCause;
            }
        }
        if (failures > 0) {
            log.warn("El barrido no pudo revisar {} nodos; se reintentan en el próximo. Primera causa: {}",
                    failures, firstCause);
        }
        stampChecked(checked);
        return flipped;
    }

    private boolean isPublishedInMotor(UUID challengeId) {
        return motorCatalog.findChallenge(challengeId).filter(MotorChallengeDetail::isPublished).isPresent();
    }

    private void stampChecked(List<UUID> checked) {
        if (checked.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        writes.executeWithoutResult(status -> nodes.markPublicationChecked(checked, now));
    }

    /**
     * Compare-and-set: marca publicado el nodo solo si sigue apuntando al desafío observado, en la
     * organización indicada, y todavía figura sin publicar.
     * @param nodeId nodo a marcar
     * @param challengeId desafío observado en el Motor
     * @param organizationId organización dueña del roadmap
     * @return true si este llamado lo marcó
     */
    private boolean flip(UUID nodeId, UUID challengeId, UUID organizationId) {
        return Boolean.TRUE.equals(writes.execute(status ->
                nodes.lockUnpublishedForOrganization(nodeId, challengeId, organizationId).map(node -> {
                    node.setChallengePublished(true);
                    node.setChallengePublishedCheckedAt(clock.instant());
                    requestRecovery(node);
                    return true;
                }).orElse(false)));
    }

    private boolean alreadyPublished(UUID nodeId, UUID challengeId) {
        return Boolean.TRUE.equals(reads.execute(status -> nodes.findById(nodeId)
                .map(node -> node.isChallengePublished() && Objects.equals(node.getChallengeId(), challengeId))
                .orElse(false)));
    }

    private void requestRecovery(NodeEntity node) {
        if (!RecoveryStartability.isStartable(node)) {
            return;
        }
        SectionEntity section = node.getSection();
        recoveryEvents.request(section.getRoadmap().getCourseCohortId(), section.getRoadmap().getId(),
                section.getId(), node.getId(), node.getChallengeId(), RecoveryModality.of(node.getType()));
    }
}
