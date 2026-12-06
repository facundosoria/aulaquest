package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * HU64: quien es dueno de cada desafio del motor.
 */
public interface ChallengeOwnerRepository extends NoDeleteRepository<ChallengeOwnerEntity, UUID> {

    /**
     * HU50 (CI-72), issue #102: serializa recomposiciones del mismo desafio para conservar su orden.
     * La propiedad se consulta tambien historicamente, igual que con findById.
     *
     * @param challengeId desafio que se va a componer
     * @return el propietario, bloqueado hasta el fin de la transaccion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ChallengeOwnerEntity> findLockedByChallengeId(UUID challengeId);

    /**
     * Lock compartido para las aperturas: espera a la baja y a la edicion, pero no a otras aperturas.
     *
     * @param challengeId desafio que se abre
     * @return el propietario, bloqueado en modo compartido hasta el fin de la transaccion
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<ChallengeOwnerEntity> findSharedByChallengeId(UUID challengeId);
    /**
     * Cuenta intentos de cualquier version, incluidas las historicas.
     * @param challengeId desafio
     * @return intentos sin cerrar
     */
    @Query("select count(d) from DraftAttemptEntity d, ContentEntity c where d.contentId = c.id "
            + "and c.challengeId = :challengeId and d.closed = false and d.deletedAt is null")
    long countOpenAttempts(@Param("challengeId") UUID challengeId);

    /**
     * Cuenta correcciones de cualquier version del desafio.
     * @param challengeId desafio
     * @return preguntas pendientes de correccion
     */
    @Query("select count(mc) from ManualCorrectionEntity mc, EvaluationItemEntity ei, "
            + "EvaluationEntity e, ContentEntity c, ContentItemEntity ci "
            + "where ei.contentItemId = ci.id and ci.deletedAt is null and mc.evaluationItemId = ei.id "
            + "and ei.evaluationId = e.id and e.contentId = c.id "
            + "and c.challengeId = :challengeId and ei.status = 'PENDING' and e.status = 'PENDING' "
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null")
    long countPendingCorrections(@Param("challengeId") UUID challengeId);

    /**
     * Cuenta apelaciones de cualquier version del desafio.
     * @param challengeId desafio
     * @return apelaciones pendientes
     */
    @Query("select count(a) from GradeAppealEntity a, ManualCorrectionEntity mc, EvaluationItemEntity ei, "
            + "EvaluationEntity e, ContentEntity c, ContentItemEntity ci where ei.contentItemId = ci.id "
            + "and ci.deletedAt is null and a.manualCorrectionId = mc.id and mc.evaluationItemId = ei.id "
            + "and ei.evaluationId = e.id and e.contentId = c.id and c.challengeId = :challengeId "
            + "and a.status = ar.edu.utn.frc.tup.p4.models.AppealStatus.PENDING and a.deletedAt is null "
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null")
    long countPendingAppeals(@Param("challengeId") UUID challengeId);
}
