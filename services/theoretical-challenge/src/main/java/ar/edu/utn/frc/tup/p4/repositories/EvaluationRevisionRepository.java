package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EvaluationRevisionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** HU53, CI-70/CI-71: cola durable y preparaciones historicas. */
public interface EvaluationRevisionRepository extends NoDeleteRepository<EvaluationRevisionEntity, UUID> {

    /** Nombre del parametro de organizacion de las consultas de conflictos. */
    String ORGANIZATION = "organizationId";

    /** Fragmento JPQL del filtro por estado de la preparacion; un solo literal para las consultas. */
    String STATUS_IS = "and r.status = '";

    /** Las tres filas cruzadas siguen vivas (HU20): preparacion, evaluacion y contenido. */
    String LIVE_ROWS = "and r.deletedAt is null and e.deletedAt is null and c.deletedAt is null ";

    /** Filtro comun de los conflictos de nota total: la preparacion incompatible del ajuste total, vigente. */
    String TOTAL_CONFLICT_STATE = STATUS_IS + RevisionStatus.INCOMPATIBLE + "' "
            + "and r.incompatibleItems = '" + RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT + "' "
            + "and r.baseGradeRevision = e.gradeRevision "
            + LIVE_ROWS
            + "and e.status <> '" + EvaluationStatus.EXPIRED + "' and e.engineExpiredAt is null "
            + "and e.engineRejectedAt is null order by r.recalculationId desc";

    /** Nombre compartido del parametro de evaluacion. */
    String EVALUATION_ID = "evaluationId";

    /** Estados que el worker puede preparar o confirmar. */
    String PROCESSABLE_STATUSES = "'" + RevisionStatus.PENDING + "', '" + RevisionStatus.PREPARING + "'";

    /**
     * CUE-02: pendientes e incompatibles se drenan antes de archivar el desafio.
     * @param challengeId desafio bloqueado por el ciclo de vida
     * @return trabajos que todavia pueden cambiar la nota
     */
    @Query("select count(r) from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c "
            + "where r.evaluationId = e.id and e.contentId = c.id and c.challengeId = :challengeId "
            + LIVE_ROWS
            + "and r.status in (" + PROCESSABLE_STATUSES + ", '" + RevisionStatus.INCOMPATIBLE + "')")
    long countUnfinishedByChallengeId(@Param("challengeId") UUID challengeId);

    /**
     * Cruce autorizado de una preparacion incompatible con una correccion anonima viva.
     * @param preparationId candidato interno; no se expone
     * @param correctionId identificador anonimo de HU34
     * @param contentId contenido propio
     * @param contentItemId pregunta para ubicar el componente del candidato
     * @param statement enunciado historico
     * @param pointsObtained puntaje docente vigente
     * @param currentPoints maximo vigente
     * @param gradeScale escala de presentacion
     * @param itemsSnapshot candidato persistido
     */
    record ConflictRow(UUID preparationId, UUID correctionId, UUID contentId, Long contentItemId,
                       String statement, BigDecimal pointsObtained, BigDecimal currentPoints,
                       Integer gradeScale, String itemsSnapshot) {
    }

    /**
     * O-6: conflicto de nota total de un intento, identificado por su id de entrega.
     * @param attemptId id de entrega del intento, el mismo que usa el endpoint de ajuste total
     * @param contentId contenido propio
     * @param currentGrade nota manual vigente
     * @param gradeScale escala de presentacion
     * @param itemsSnapshot candidato durable
     */
    record TotalGradeConflictRow(UUID attemptId, UUID contentId, BigDecimal currentGrade,
                                 Integer gradeScale, String itemsSnapshot) {
    }

    /**
     * O-6: consulta solo ajustes totales en conflicto de contenidos propios. No requiere correccion manual:
     * un intento 100 % autocorregido tambien aparece. Puede devolver mas de una preparacion por intento, en
     * orden de pedido descendente; quien llama conserva la mas nueva.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad docente del gateway
     * @return conflictos de nota total, de la preparacion mas nueva a la mas vieja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository$TotalGradeConflictRow("
            + "e.deliveryId, c.id, e.grade, c.gradeScale, r.itemsSnapshot) "
            + "from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c "
            + "where r.evaluationId = e.id and e.contentId = c.id and c.authorId = :teacherId "
            + "and c.courseCohortId is null and c.organizationId = :organizationId " + TOTAL_CONFLICT_STATE)
    List<TotalGradeConflictRow> findTotalGradeConflictsOf(@Param(ORGANIZATION) UUID organizationId,
                                                           @Param("teacherId") String teacherId);

    /**
     * O-6 por curso: los conflictos de nota total de los cuestionarios del curso, para cualquier docente del curso.
     * @param organizationId HU112: the caller's organization
     * @param cohortId curso del cuestionario
     * @return conflictos de nota total, de la preparacion mas nueva a la mas vieja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository$TotalGradeConflictRow("
            + "e.deliveryId, c.id, e.grade, c.gradeScale, r.itemsSnapshot) "
            + "from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c "
            + "where r.evaluationId = e.id and e.contentId = c.id and c.courseCohortId = :cohortId "
            + "and c.organizationId = :organizationId " + TOTAL_CONFLICT_STATE)
    List<TotalGradeConflictRow> findTotalGradeConflictsInCourse(@Param(ORGANIZATION) UUID organizationId,
                                                                 @Param("cohortId") UUID cohortId);

    /**
     * Solo conflictos de contenidos propios; no filtra la version historica de la pregunta (HU11).
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad docente del gateway
     * @return componentes manuales de candidatos incompatibles, sin datos del alumno
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository$ConflictRow("
            + "r.id, mc.id, c.id, ci.id, ci.itemVersion.statement, ei.pointsObtained, ei.pointsAssigned, c.gradeScale, "
            + "r.itemsSnapshot) from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c, "
            + "EvaluationItemEntity ei, ContentItemEntity ci, ManualCorrectionEntity mc "
            + "where r.evaluationId = e.id and e.contentId = c.id and ei.evaluationId = e.id "
            + "and ei.contentItemId = ci.id and ci.content.id = c.id and mc.evaluationItemId = ei.id "
            + "and c.authorId = :teacherId and c.courseCohortId is null and c.organizationId = :organizationId "
            + STATUS_IS + RevisionStatus.INCOMPATIBLE + "' "
            + LIVE_ROWS
            + "and ei.deletedAt is null and ci.deletedAt is null and mc.deletedAt is null "
            + "and e.status <> '" + EvaluationStatus.EXPIRED + "' and e.engineExpiredAt is null "
            + "and e.engineRejectedAt is null order by mc.id, r.recalculationId")
    List<ConflictRow> findConflictsOf(@Param(ORGANIZATION) UUID organizationId,
                                      @Param("teacherId") String teacherId);

    /**
     * Candidatas en orden total de pedido; se vuelven a leer bajo bloqueo de evaluacion.
     * @param organizationId organizacion dueña de la evaluacion
     * @param page limite de la vuelta
     * @return ids de trabajos todavia pendientes
     */
    @Query("select r.id from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c "
            + "where r.evaluationId = e.id and e.contentId = c.id and c.organizationId = :organizationId "
            + "and r.status in (" + PROCESSABLE_STATUSES + ") "
            + "and r.deletedAt is null order by r.recalculationId, r.evaluationId")
    List<UUID> findPending(@Param(ORGANIZATION) UUID organizationId, Pageable page);

    /**
     * Trabajo pendiente o incompatible de una evaluacion, en orden de pedido.
     * @param evaluationId evaluacion ya bloqueada
     * @return trabajos vivos
     */
    @Query("select r from EvaluationRevisionEntity r where r.evaluationId = :evaluationId "
            + "and r.status in (" + PROCESSABLE_STATUSES + ", '"
            + RevisionStatus.INCOMPATIBLE + "') and r.deletedAt is null "
            + "order by r.recalculationId")
    List<EvaluationRevisionEntity> findUnfinished(@Param(EVALUATION_ID) UUID evaluationId);

    /**
     * Evalua el orden bajo el bloqueo, incluso con mas de un worker.
     * @param evaluationId evaluacion
     * @param recalculationId pedido que se quiere confirmar
     * @return si hay un pedido anterior todavia procesable
     */
    @Query("select count(r) > 0 from EvaluationRevisionEntity r where r.evaluationId = :evaluationId "
            + "and r.recalculationId < :recalculationId and r.status in (" + PROCESSABLE_STATUSES + ") and r.deletedAt is null")
    boolean hasEarlier(@Param(EVALUATION_ID) UUID evaluationId, @Param("recalculationId") Long recalculationId);

    /**
     * Una incompatibilidad vieja no puede pisar un pedido posterior ya aplicado.
     * @param evaluationId entrega
     * @param recalculationId pedido viejo
     * @return si ya se confirmo un trabajo mas nuevo
     */
    @Query("select count(r) > 0 from EvaluationRevisionEntity r where r.evaluationId = :evaluationId "
            + "and r.recalculationId > :recalculationId and r.status = '" + RevisionStatus.CONFIRMED + "' and r.deletedAt is null")
    boolean hasNewerConfirmed(@Param(EVALUATION_ID) UUID evaluationId, @Param("recalculationId") Long recalculationId);

    /**
     * O-6: el profesor ya eligio la nota calculada sobre esta revision de la nota. Elegirla con la misma nota
     * no crea revision, asi que la eleccion se reconoce porque el conflicto confirmado apunta a la revision vigente.
     * @param evaluationId entrega
     * @param gradeRevision la revision vigente de la nota
     * @return si hay un conflicto de ajuste total confirmado con esa revision
     */
    @Query("select count(r) > 0 from EvaluationRevisionEntity r where r.evaluationId = :evaluationId "
            + STATUS_IS + RevisionStatus.CONFIRMED + "' and r.incompatibleItems = '"
            + RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT + "' and r.gradeRevision = :gradeRevision and r.deletedAt is null")
    boolean existsCalculatedChoice(@Param(EVALUATION_ID) UUID evaluationId, @Param("gradeRevision") int gradeRevision);

    /**
     * Un criterio posterior compatible resuelve los conflictos tecnicos que dejo atras.
     * El llamador conserva el bloqueo de la evaluacion y su transaccion.
     * @param evaluationId entrega
     * @param recalculationId pedido compatible ya aplicado
     * @param at instante del descarte
     */
    @Modifying(flushAutomatically = true)
    @Query("update EvaluationRevisionEntity r set r.status = '" + RevisionStatus.DISCARDED + "', r.completedAt = :at "
            + "where r.evaluationId = :evaluationId and r.recalculationId < :recalculationId "
            + STATUS_IS + RevisionStatus.INCOMPATIBLE + "' and r.deletedAt is null")
    void discardEarlierConflicts(@Param(EVALUATION_ID) UUID evaluationId, @Param("recalculationId") Long recalculationId,
                                 @Param("at") Instant at);


    /**
     * Consulta conflictos del curso autorizado.
     * @param organizationId HU112: the caller's organization
     * @param cohortId curso
     * @return conflictos anonimos
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository$ConflictRow("
            + "r.id, mc.id, c.id, ci.id, ci.itemVersion.statement, ei.pointsObtained, ei.pointsAssigned, c.gradeScale, "
            + "r.itemsSnapshot) from EvaluationRevisionEntity r, EvaluationEntity e, ContentEntity c, "
            + "EvaluationItemEntity ei, ContentItemEntity ci, ManualCorrectionEntity mc "
            + "where r.evaluationId = e.id and e.contentId = c.id and ei.evaluationId = e.id "
            + "and ei.contentItemId = ci.id and ci.content.id = c.id and mc.evaluationItemId = ei.id "
            + "and c.courseCohortId = :cohortId and c.organizationId = :organizationId "
            + STATUS_IS + RevisionStatus.INCOMPATIBLE + "' "
            + LIVE_ROWS
            + "and ei.deletedAt is null and ci.deletedAt is null and mc.deletedAt is null "
            + "and e.status <> '" + EvaluationStatus.EXPIRED + "' and e.engineExpiredAt is null "
            + "and e.engineRejectedAt is null order by mc.id, r.recalculationId")
    List<ConflictRow> findConflictsInCourse(@Param(ORGANIZATION) UUID organizationId,
                                            @Param("cohortId") UUID cohortId);
}
