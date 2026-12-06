package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.DeactivationCheckResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.models.ChallengeOperation;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** La baja definitiva pertenece al Motor; aca solo se conserva y se impiden escrituras futuras. */
@Service
@RequiredArgsConstructor
public class ChallengeLifecycleService {
    /** CUE-02: motivo aditivo del impedimento, compartido por consulta y baja. */
    public static final String PENDING_RECALCULATIONS = "PENDING_RECALCULATIONS";

    /** Lock compartido con la composicion. */
    private final ChallengeOwnerRepository owners;
    /** Versiones que siguen siendo legibles. */
    private final ContentRepository contents;
    /** Permisos del cuestionario. */
    private final ContentAccessGuard access;
    /** Auditoria transaccional. */
    private final ChallengeHistoryService history;

    /** Trabajo academico aceptado que no se puede descartar al archivar. */
    private final EvaluationRevisionRepository revisions;

    /**
     * Serializa las escrituras y aperturas con el archivado.
     * @param challengeId desafio
     */
    @Transactional
    public void requireActive(final UUID challengeId) {
        rejectDeactivated(owners.findLockedByChallengeId(challengeId));
    }

    /**
     * Serializa con el archivado cada desafio de la lista.
     * @param challengeIds desafios
     */
    @Transactional
    public void requireActive(final Collection<UUID> challengeIds) {
        challengeIds.forEach(this::requireActive);
    }

    /**
     * Rechaza un desafio dado de baja sin tomar ningun lock: para simular una edicion, que no escribe nada y se
     * ejecuta en una transaccion de solo lectura (PostgreSQL no permite {@code FOR UPDATE} en ella).
     * @param challengeIds desafios
     */
    @Transactional(readOnly = true)
    public void requireNotDeactivated(final Collection<UUID> challengeIds) {
        challengeIds.forEach(challengeId -> rejectDeactivated(owners.findById(challengeId)));
    }

    /**
     * Igual que {@link #requireActive}, con lock compartido: un examen con muchos alumnos no abre de a uno.
     * @param challengeId desafio
     */
    @Transactional
    public void requireActiveForOpening(final UUID challengeId) {
        rejectDeactivated(owners.findSharedByChallengeId(challengeId));
    }

    private static void rejectDeactivated(final Optional<ChallengeOwnerEntity> owner) {
        owner.filter(found -> found.getDeactivatedAt() != null).ifPresent(found -> {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el desafio esta dado de baja");
        });
    }

    /**
     * Informa impedimentos, sin ejecutar la baja.
     * @param userId escritor o administrador
     * @param challengeId desafio
     * @return conteos y motivos
     */
    @Transactional(readOnly = true)
    public DeactivationCheckResponse check(final String userId, final UUID challengeId) {
        final ContentEntity content = contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "el desafio no tiene cuestionario"));
        if (!ContentAccessGuard.isAdmin()) {
            access.requireWriter(content, userId);
        }
        return reasonsOf(challengeId);
    }

    /**
     * Lo mismo que {@link #check} para el motor, que consulta antes de archivar: sin usuario, porque el motor es un
     * servicio y no tiene un escritor del curso que mirar. La organizacion la valida quien llama.
     * @param challengeId desafio
     * @return conteos y motivos
     */
    @Transactional(readOnly = true)
    public DeactivationCheckResponse checkForEngine(final UUID challengeId) {
        return reasonsOf(challengeId);
    }

    private DeactivationCheckResponse reasonsOf(final UUID challengeId) {
        final long open = owners.countOpenAttempts(challengeId);
        final long corrections = owners.countPendingCorrections(challengeId);
        final long appeals = owners.countPendingAppeals(challengeId);
        final List<String> reasons = new ArrayList<>();
        if (open > 0) {
            reasons.add("OPEN_ATTEMPTS");
        }
        if (corrections > 0) {
            reasons.add("PENDING_CORRECTIONS");
        }
        if (appeals > 0) {
            reasons.add("PENDING_APPEALS");
        }
        if (revisions.countUnfinishedByChallengeId(challengeId) > 0) {
            reasons.add(PENDING_RECALCULATIONS);
        }
        if (owners.findById(challengeId).filter(owner -> owner.getDeactivatedAt() != null).isPresent()) {
            reasons.add("DEACTIVATED");
        }
        return new DeactivationCheckResponse(reasons.isEmpty(), reasons, open, corrections, appeals);
    }

    /**
     * Aplica el hecho informado por el Motor una sola vez, sin recalcular notas.
     * @param organizationId HU112: organizacion validada del evento; una baja no cruza organizaciones
     * @param challengeId desafio
     * @param actorId identidad informada por el Motor
     * @param at instante del archivado
     */
    @Transactional
    public void deactivate(final UUID organizationId, final UUID challengeId, final String actorId,
                           final Instant at) {
        final ChallengeOwnerEntity owner = owners.findLockedByChallengeId(challengeId).orElse(null);
        if (owner == null) {
            // El Motor puede archivar antes de la primera composicion: la fila guarda la baja y la composicion
            // posterior la encuentra. author_id es obligatorio; queda quien archivo.
            final ChallengeOwnerEntity archived = new ChallengeOwnerEntity(challengeId, organizationId, actorId, at);
            archived.setDeactivatedAt(at);
            archived.setDeactivatedBy(actorId);
            owners.saveAndFlush(archived);
            return;
        }
        if (!organizationId.equals(owner.getOrganizationId())) {
            throw new IllegalArgumentException("el desafio es de otra organizacion que la del evento");
        }
        if (owner.getDeactivatedAt() != null) {
            return;
        }
        // CUE-02: repetir bajo el lock cierra la ventana desde el deactivation-check del Motor.
        if (revisions.countUnfinishedByChallengeId(challengeId) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "el desafio tiene recalculos pendientes: " + PENDING_RECALCULATIONS);
        }
        owner.setDeactivatedAt(at);
        owner.setDeactivatedBy(actorId);
        owners.save(owner);
        contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId).ifPresent(content ->
                history.record(content, ChallengeOperation.DEACTIVATE, actorId, null, Map.of("archived_at", at)));
    }
}
