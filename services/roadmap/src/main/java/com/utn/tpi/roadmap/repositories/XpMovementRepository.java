package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.XpSourceType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Movimientos de XP.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface XpMovementRepository extends JpaRepository<XpMovementEntity, UUID>,
        JpaSpecificationExecutor<XpMovementEntity> {

    /** Reused cohort binding name. */
    String COURSE_COHORT_ID = "courseCohortId";

    /** Aggregates personal course XP per local date, bounded by the requested range.
     * Groups by the first output column because PostgreSQL cannot match a parameterized
     * {@code CAST} repeated in {@code GROUP BY}: Hibernate binds each occurrence separately.
     * @param courseCohortId cohort, never a global query
     * @param studentId target student
     * @param from first inclusive instant
     * @param to exclusive upper instant
     * @param zone local calendar zone
     * @param organizationId organization owning the movements
     * @return local SQL date and signed XP sum, at most one row per date
     */
    @Query(value = "SELECT CAST(recorded_at AT TIME ZONE :zone AS DATE), SUM(xp) FROM xp_movement "
            + "WHERE course_cohort_id = :courseCohortId AND student_id = :studentId "
            + "AND organization_id = :organizationId "
            + "AND counted_in_course = TRUE AND deleted_at IS NULL "
            + "AND recorded_at >= :from AND recorded_at < :to "
            + "GROUP BY 1", nativeQuery = true)
    List<Object[]> findStudentDailyXp(@Param(COURSE_COHORT_ID) UUID courseCohortId,
                                      @Param("studentId") UUID studentId,
                                      @Param("from") Instant from, @Param("to") Instant to,
                                      @Param("zone") String zone,
                                      @Param("organizationId") UUID organizationId);

    /** Alumnos con algún movimiento de XP en la cohorte desde un instante,
     * sume o no al curso: un movimiento en un roadmap ROADMAP también es actividad.
     * Comprar un cofre no es estudiar: las filas MARKET_CHEST no cuentan (#476).
     * @param courseCohortId cohorte consultada
     * @param since instante inicial inclusivo
     * @return alumnos con movimientos en el período
     */
    @Query("SELECT DISTINCT m.studentId FROM XpMovementEntity m WHERE m.courseCohortId = :courseCohortId "
            + "AND m.recordedAt >= :since AND (m.resultRevision IS NULL OR m.resultRevision = 1) "
            + "AND m.sourceType = com.utn.tpi.roadmap.models.XpSourceType.CHALLENGE")
    List<UUID> findStudentIdsWithMovementSince(@Param(COURSE_COHORT_ID) UUID courseCohortId,
                                                @Param("since") Instant since);

    /** Movimientos de la cohorte entre instantes; los que no suman al curso traen XP 0.
     * @param courseCohortId cohorte consultada
     * @param from instante inicial inclusivo
     * @param to instante final exclusivo
     * @return filas de alumno, instante y XP que suma al curso
     */
    @Query("SELECT m.studentId, m.recordedAt, CASE WHEN m.countedInCourse = true THEN m.xp ELSE 0 END "
            + "FROM XpMovementEntity m WHERE m.courseCohortId = :courseCohortId "
            + "AND m.recordedAt >= :from AND m.recordedAt < :to")
    List<Object[]> findCourseMovementsBetween(@Param(COURSE_COHORT_ID) UUID courseCohortId,
                                               @Param("from") Instant from, @Param("to") Instant to);

    /** Alumnos activos por movimientos originales; las compensaciones no son actividad,
     * y los premios de cofre tampoco (#476).
     * @param courseCohortId cohorte
     * @param from inicio inclusivo
     * @param to fin exclusivo
     * @return alumnos e instante de actividad
     */
    @Query("SELECT DISTINCT m.studentId, m.recordedAt FROM XpMovementEntity m WHERE m.courseCohortId = :courseCohortId "
            + "AND m.recordedAt >= :from AND m.recordedAt < :to AND (m.resultRevision IS NULL OR m.resultRevision = 1) "
            + "AND m.sourceType = com.utn.tpi.roadmap.models.XpSourceType.CHALLENGE")
    List<Object[]> findCourseActivityMovementsBetween(@Param("courseCohortId") UUID courseCohortId,
                                                       @Param("from") Instant from, @Param("to") Instant to);

    /**
     * Indica si el evento ya se procesó.
     * @param eventId evento
     * @return true si ya está registrado
     */
    boolean existsByEventId(UUID eventId);

    /**
     * Indica si un origen externo ya acreditó XP (#476): una orden de Mercado
     * paga una sola vez aunque llegue con otro {@code event_id}.
     * @param sourceType origen del XP
     * @param referenceId id externo, como el {@code order_id} de Mercado
     * @return true si ya hay una fila de ese origen con esa referencia
     */
    boolean existsBySourceTypeAndReferenceId(XpSourceType sourceType, String referenceId);

    /**
     * XP del alumno en la cohorte que vino de un origen dado (#476). Las reglas
     * de XP mínimo lo descuentan del {@code total_xp}: el XP de cofre no abre nodos.
     * @param courseCohortId cohorte
     * @param studentId alumno
     * @param sourceType origen sumado
     * @return el XP de ese origen; 0 sin filas
     */
    @Query("SELECT COALESCE(SUM(m.xp), 0) FROM XpMovementEntity m WHERE m.courseCohortId = :courseCohortId "
            + "AND m.studentId = :studentId AND m.sourceType = :sourceType AND m.countedInCourse = true")
    long sumCourseXpBySource(@Param(COURSE_COHORT_ID) UUID courseCohortId, @Param("studentId") UUID studentId,
                             @Param("sourceType") XpSourceType sourceType);

    /**
     * Indica si el alumno tiene algún intento cerrado en el nodo, aprobado o no.
     * @param studentId estudiante
     * @param nodeId nodo resuelto al registrar el cierre
     * @return true si hay un movimiento de ese alumno en ese nodo
     */
    boolean existsByStudentIdAndNodeId(UUID studentId, UUID nodeId);

    /**
     * Nodos con al menos un intento cerrado del alumno, en una sola consulta.
     * @param studentId estudiante
     * @param nodeIds nodos consultados
     * @return identificadores de nodo con movimiento, sin repetir
     */
    @Query("SELECT DISTINCT m.nodeId FROM XpMovementEntity m WHERE m.studentId = :studentId "
            + "AND m.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByStudentIdAndNodeIdIn(@Param("studentId") UUID studentId,
                                                 @Param("nodeIds") Collection<UUID> nodeIds);

    /**
     * Alumnos con algún intento cerrado en el nodo, aprobado o no.
     * @param nodeId nodo resuelto al registrar el cierre
     * @return ids de alumno sin repetir
     */
    @Query("SELECT DISTINCT m.studentId FROM XpMovementEntity m WHERE m.nodeId = :nodeId")
    List<UUID> findStudentIdsByNodeId(@Param("nodeId") UUID nodeId);

    /**
     * Nodos, entre los dados, con algún intento cerrado de cualquier alumno.
     * @param nodeIds nodos consultados
     * @return identificadores de nodo, sin repetir
     */
    @Query("SELECT DISTINCT m.nodeId FROM XpMovementEntity m WHERE m.nodeId IN :nodeIds")
    List<UUID> findNodeIdsByNodeIdIn(@Param("nodeIds") Collection<UUID> nodeIds);

    /** Movimientos vigentes del alumno en un nodo, de todos sus intentos.
     * @param studentId estudiante
     * @param nodeId nodo resuelto al registrar el cierre
     * @return filas sin orden garantizado
     */
    List<XpMovementEntity> findByStudentIdAndNodeId(UUID studentId, UUID nodeId);

    /** Movimientos vigentes de un desafío en un roadmap, de todos los alumnos (#471).
     * @param roadmapId roadmap del cierre
     * @param challengeId desafío
     * @return filas sin orden garantizado
     */
    List<XpMovementEntity> findByRoadmapIdAndChallengeId(UUID roadmapId, UUID challengeId);

    /** Movimientos vigentes del alumno en un desafío de un roadmap (#471).
     * @param studentId estudiante
     * @param roadmapId roadmap del cierre
     * @param challengeId desafío
     * @return filas sin orden garantizado
     */
    List<XpMovementEntity> findByStudentIdAndRoadmapIdAndChallengeId(UUID studentId, UUID roadmapId,
                                                                      UUID challengeId);

    /** Evidencia local de un evento para verificar reenvíos.
     * @param eventId identidad del envelope
     * @return movimiento, si se aplicó
     */
    Optional<XpMovementEntity> findByEventId(UUID eventId);

    /** Movimientos vigentes de un intento en orden de revisión.
     * @param attemptId intento del Motor
     * @return filas ordenadas por revisión
     */
    List<XpMovementEntity> findByAttemptIdOrderByResultRevisionAsc(UUID attemptId);

    /**
     * Historial de XP de un alumno en un curso, paginado (H6, endpoint de depuración).
     * @param studentId alumno
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param pageable paginación y orden
     * @return la página de movimientos
     */
    Page<XpMovementEntity> findByStudentIdAndCourseCohortId(UUID studentId, UUID courseCohortId, Pageable pageable);

    /**
     * XP propio del alumno en un roadmap: sus movimientos que no sumaron al
     * curso (T-17.3).
     * @param roadmapId roadmap
     * @param studentId alumno
     * @return el XP; 0 sin movimientos
     */
    @Query("SELECT COALESCE(SUM(m.xp), 0) FROM XpMovementEntity m "
            + "WHERE m.roadmapId = :roadmapId AND m.studentId = :studentId AND m.countedInCourse = false")
    long sumXp(@Param("roadmapId") UUID roadmapId, @Param("studentId") UUID studentId);

    /**
     * XP propio de cada alumno en un roadmap, para su ranking (T-17.3).
     * @param roadmapId roadmap
     * @return filas {@code [studentId, xp]}; sin fila = sin XP
     */
    @Query("SELECT m.studentId, SUM(m.xp) FROM XpMovementEntity m "
            + "WHERE m.roadmapId = :roadmapId AND m.countedInCourse = false GROUP BY m.studentId")
    List<Object[]> sumXpByStudent(@Param("roadmapId") UUID roadmapId);

    /**
     * Último movimiento con XP del curso, por alumno (desempate RF-RNK-11).
     * @param courseCohortId cohorte del curso
     * @return filas {@code [studentId, recordedAt]}: consumo, no hecho
     */
    @Query("SELECT m.studentId, MAX(m.recordedAt) FROM XpMovementEntity m "
            + "WHERE m.courseCohortId = :courseCohortId AND m.countedInCourse = true AND m.xp <> 0 "
            + "GROUP BY m.studentId")
    List<Object[]> lastXpAtByStudentInCourse(@Param(COURSE_COHORT_ID) UUID courseCohortId);

    /**
     * Último movimiento con XP propio del roadmap, por alumno (RF-RNK-11).
     * @param roadmapId roadmap con XP propio
     * @return filas {@code [studentId, recordedAt]}: consumo, no hecho
     */
    @Query("SELECT m.studentId, MAX(m.recordedAt) FROM XpMovementEntity m "
            + "WHERE m.roadmapId = :roadmapId AND m.countedInCourse = false AND m.xp <> 0 "
            + "GROUP BY m.studentId")
    List<Object[]> lastXpAtByStudentInRoadmap(@Param("roadmapId") UUID roadmapId);

    /**
     * Promedio de la mejor nota de cada desafío rendido por cada alumno en los
     * roadmaps del ámbito del ranking (T-45.11, D1). Solo cuenta intentos con nota,
     * registros vigentes y no repeticiones de nodos ya aprobados (#270).
     * @param roadmapIds roadmaps del ámbito; no vacío
     * @param organizationId organization owning the rows
     * @return filas {@code [studentId, avgScore]}; sin fila = sin notas
     */
    @Query(value = "SELECT CAST(student_id AS VARCHAR), AVG(best * 1.0) FROM ("
            + " SELECT student_id, challenge_id, MAX(score) AS best FROM xp_movement"
            + " WHERE organization_id = :organizationId AND roadmap_id IN (:roadmapIds) "
            + "AND score IS NOT NULL AND deleted_at IS NULL"
            + " AND post_pass_repeat = FALSE"
            + " AND (id_attempt IS NULL OR result_revision = (SELECT MAX(r.result_revision) FROM xp_movement r"
            + " WHERE r.id_attempt = xp_movement.id_attempt AND r.deleted_at IS NULL))"
            + " GROUP BY student_id, challenge_id) t"
            + " GROUP BY student_id", nativeQuery = true)
    List<Object[]> findAverageBestScoresByStudentForOrganization(@Param("roadmapIds") Collection<UUID> roadmapIds,
                                                                  @Param("organizationId") UUID organizationId);

    /**
     * Computes score tiebreaks for the current organization.
     * @param roadmapIds ranking scope roadmap identifiers
     * @return rows containing student id and average score
     */
    default List<Object[]> findAverageBestScoresByStudent(Collection<UUID> roadmapIds) {
        return findAverageBestScoresByStudentForOrganization(roadmapIds, OrganizationContext.requireCurrent());
    }
}
