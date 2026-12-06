package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * HU122 - Las apelaciones de las preguntas abiertas.
 *
 * <p>Todas las consultas filtran la baja logica de cada tabla que cruzan (HU20); la version de la
 * pregunta no, porque una entrega ya corregida la sigue leyendo aunque se haya dado de baja (HU11).</p>
 */
public interface GradeAppealRepository extends NoDeleteRepository<GradeAppealEntity, UUID> {

    /** Parametro del estado de la apelacion. */
    String PENDING_PARAM = "pending";

    /** Proyeccion de los conteos de apelaciones. */
    String COUNT_APPEALS = "select count(a) ";

    /** HU112: the name of the organization parameter that every appeal query filters by. */
    String ORGANIZATION = "organizationId";

    /** El parametro del docente en las consultas de sus contenidos. */
    String TEACHER = "teacherId";

    /** El parametro del curso en las consultas de sus contenidos. */
    String COHORT = "cohortId";

    /** Los cruces de una apelacion pendiente con su pregunta, su entrega y el contenido del docente. */
    String PENDING_OF_TEACHER = "from GradeAppealEntity a, ManualCorrectionEntity mc, EvaluationItemEntity ei, "
            + "EvaluationEntity e, ContentItemEntity ci "
            + "where mc.id = a.manualCorrectionId and ei.id = mc.evaluationItemId and e.id = ei.evaluationId "
            + "and ci.id = ei.contentItemId and ci.content.authorId = :teacherId "
            + "and ci.content.courseCohortId is null and ci.content.organizationId = :organizationId "
            + "and a.status = :pending "
            + "and a.deletedAt is null and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null "
            + "and ci.deletedAt is null and ci.content.deletedAt is null ";

    /** Apelaciones del curso autorizado. */
    String PENDING_OF_COURSE = "from GradeAppealEntity a, ManualCorrectionEntity mc, EvaluationItemEntity ei, "
            + "EvaluationEntity e, ContentItemEntity ci "
            + "where mc.id = a.manualCorrectionId and ei.id = mc.evaluationItemId and e.id = ei.evaluationId "
            + "and ci.id = ei.contentItemId and ci.content.courseCohortId = :cohortId "
            + "and ci.content.organizationId = :organizationId and a.status = :pending "
            + "and a.deletedAt is null and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null "
            + "and ci.deletedAt is null and ci.content.deletedAt is null ";

    /**
     * La pregunta abierta de un intento que el alumno quiere apelar.
     *
     * @param correctionId    la entrada de la cola de esa respuesta
     * @param evaluationId    la evaluacion
     * @param evaluationStatus el estado de la evaluacion
     * @param pointsObtained  el puntaje actual, o {@code null} si todavia espera al profesor
     */
    record AppealTarget(UUID correctionId, UUID evaluationId, String evaluationStatus, BigDecimal pointsObtained) {
    }

    /**
     * Busca exclusivamente una respuesta abierta de un intento, aunque la cola tambien registre cortas.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param attemptId     el intento del motor
     * @param itemVersionId la version de la pregunta que vio el alumno
     * @return la respuesta, si existe y nada esta dado de baja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository$AppealTarget("
            + "mc.id, e.id, e.status, ei.pointsObtained) "
            + "from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, ContentItemEntity ci "
            + "where e.deliveryId = :attemptId and ci.itemVersion.id = :itemVersionId "
            + "and ei.evaluationId = e.id and ei.contentItemId = ci.id and mc.evaluationItemId = ei.id "
            + "and ci.content.organizationId = :organizationId "
            + "and ci.itemVersion.type = ar.edu.utn.frc.tup.p4.models.ItemType.OPEN_ANSWER "
            + "and ci.content.deletedAt is null "
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null and ci.deletedAt is null")
    Optional<AppealTarget> findTarget(@Param(ORGANIZATION) UUID organizationId, @Param("attemptId") UUID attemptId,
                                      @Param("itemVersionId") Long itemVersionId);

    /**
     * Cuando se completo la nota de la entrega: la ultima correccion de sus preguntas abiertas. De aca se
     * cuentan los dias para apelar.
     *
     * @param evaluationId la evaluacion
     * @return el instante, o {@code null} si ninguna pregunta se corrigio
     */
    @Query("select max(mc.correctedAt) from ManualCorrectionEntity mc, EvaluationItemEntity ei, ContentItemEntity ci "
            + "where ei.id = mc.evaluationItemId and ei.evaluationId = :evaluationId "
            + "and ci.id = ei.contentItemId and ci.itemVersion.type = ar.edu.utn.frc.tup.p4.models.ItemType.OPEN_ANSWER "
            + "and mc.deletedAt is null and ei.deletedAt is null and ci.deletedAt is null and ci.content.deletedAt is null")
    Instant findGradeCompletedAt(@Param("evaluationId") UUID evaluationId);

    /**
     * Si la pregunta ya tiene una apelacion activa (HU122-CA3).
     *
     * @param manualCorrectionId la entrada de la cola
     * @return {@code true} si existe una sin dar de baja
     */
    boolean existsByManualCorrectionIdAndDeletedAtIsNull(UUID manualCorrectionId);

    /**
     * Una apelacion del alumno con la version de la pregunta, para que sepa cual es.
     *
     * @param appeal        la apelacion
     * @param itemVersionId la version de la pregunta
     */
    record StudentAppealRow(GradeAppealEntity appeal, Long itemVersionId) {
    }

    /**
     * Las apelaciones del alumno en un intento.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param studentId el alumno del gateway
     * @param attemptId el intento
     * @return las apelaciones, la mas vieja primero
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository$StudentAppealRow(a, ci.itemVersion.id) "
            + "from GradeAppealEntity a, ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentItemEntity ci "
            + "where a.studentId = :studentId and e.deliveryId = :attemptId and mc.id = a.manualCorrectionId "
            + "and ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ci.id = ei.contentItemId "
            + "and a.deletedAt is null and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null "
            + "and ci.deletedAt is null and ci.content.organizationId = :organizationId "
            + "order by a.createdAt asc, a.id asc")
    List<StudentAppealRow> findOfStudent(@Param(ORGANIZATION) UUID organizationId, @Param("studentId") String studentId,
                                         @Param("attemptId") UUID attemptId);

    /**
     * Una apelacion pendiente de la bandeja del docente, sin ningun dato del alumno ni del intento (HU56).
     *
     * @param appealId        la apelacion
     * @param correctionId    la entrada de la cola, para ver su historial
     * @param contentId       el contenido
     * @param challengeId     el desafio del contenido, para acotar la bandeja a todas sus versiones
     * @param maxPoints       lo que vale la pregunta
     * @param itemVersionId   la version vista, para ubicar la respuesta en el snapshot
     * @param statement       el enunciado
     * @param payload         el payload, con la consigna
     * @param answersSnapshot las respuestas congeladas de la entrega
     * @param gradeScale      la escala del contenido (HU71)
     * @param reason          el motivo del alumno
     * @param previousPoints  el puntaje apelado
     * @param createdAt       cuando se apelo
     */
    record PendingAppealRow(UUID appealId, UUID correctionId, UUID contentId, UUID challengeId, BigDecimal maxPoints,
                            Long itemVersionId, String statement, String payload, String answersSnapshot,
                            Integer gradeScale, String reason, BigDecimal previousPoints, Instant createdAt) {
    }

    /**
     * Las apelaciones pendientes de los contenidos del docente, de la mas vieja a la mas nueva.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el docente del gateway
     * @param pending   {@link AppealStatus#PENDING}
     * @return una fila por apelacion
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository$PendingAppealRow("
            + "a.id, mc.id, ci.content.id, ci.content.challengeId, ci.points, ci.itemVersion.id, ci.itemVersion.statement, "
            + "ci.itemVersion.payload, e.answersSnapshot, ci.content.gradeScale, a.reason, a.previousPoints, "
            + "a.createdAt) "
            + PENDING_OF_TEACHER
            + "order by a.createdAt asc, a.id asc")
    List<PendingAppealRow> findPendingOf(@Param(ORGANIZATION) UUID organizationId, @Param(TEACHER) String teacherId,
                                         @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Cuantas apelaciones esperan al docente, para el contador del menu.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el docente del gateway
     * @param pending   {@link AppealStatus#PENDING}
     * @return la cantidad
     */
    @Query(COUNT_APPEALS + PENDING_OF_TEACHER)
    long countPendingOf(@Param(ORGANIZATION) UUID organizationId, @Param(TEACHER) String teacherId,
                        @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * HU112 - The organization of an appeal, inherited from the content of its correction. The content may have
     * been logically deleted later: the appeal still belongs to it.
     *
     * @param appealId the appeal
     * @return its organization, or empty if the appeal does not exist
     */
    @Query("select ci.content.organizationId from GradeAppealEntity a, ManualCorrectionEntity mc, "
            + "EvaluationItemEntity ei, ContentItemEntity ci where a.id = :id and mc.id = a.manualCorrectionId "
            + "and ei.id = mc.evaluationItemId and ci.id = ei.contentItemId")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID appealId);

    /**
     * Cuantas apelaciones esperan al docente en un contenido especifico.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el docente del gateway
     * @param contentId el contenido del docente
     * @param pending   {@link AppealStatus#PENDING}
     * @return la cantidad
     */
    @Query(COUNT_APPEALS + PENDING_OF_TEACHER + "and ci.content.id = :contentId")
    long countPendingOfContent(@Param(ORGANIZATION) UUID organizationId, @Param(TEACHER) String teacherId,
                               @Param("contentId") UUID contentId, @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Cuantas apelaciones esperan al docente en todas las versiones de un desafio: cada version compone
     * un contenido nuevo, y un intento de una version vieja tambien se puede apelar.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el docente del gateway
     * @param challengeId el desafio del motor
     * @param pending   {@link AppealStatus#PENDING}
     * @return la cantidad
     */
    @Query(COUNT_APPEALS + PENDING_OF_TEACHER + "and ci.content.challengeId = :challengeId")
    long countPendingOfChallenge(@Param(ORGANIZATION) UUID organizationId, @Param(TEACHER) String teacherId,
                                 @Param("challengeId") UUID challengeId, @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * La apelacion bloqueada para resolverla: dos resoluciones a la vez se ordenan y la segunda la ve resuelta.
     *
     * @param id la apelacion
     * @return la apelacion, si existe y no esta dada de baja
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from GradeAppealEntity a where a.id = :id and a.deletedAt is null")
    Optional<GradeAppealEntity> lockById(@Param("id") UUID id);

    /**
     * HU112 - The appeals of a student inside one organization, by the organization of the content of their correction.
     * Logical deletes are not filtered: a deleted appeal still carries the student identifier (HU19-CA3).
     *
     * @param organizationId the ADMIN's organization; appeals of another organization are never listed
     * @param studentId      the original student identifier
     * @return the appeal ids
     */
    @Query("select a.id from GradeAppealEntity a, ManualCorrectionEntity mc, EvaluationItemEntity ei, "
            + "ContentItemEntity ci where a.studentId = :studentId and mc.id = a.manualCorrectionId "
            + "and ei.id = mc.evaluationItemId and ci.id = ei.contentItemId "
            + "and ci.content.organizationId = :organizationId")
    List<UUID> findIdsOfStudent(@Param(ORGANIZATION) UUID organizationId, @Param("studentId") String studentId);

    /**
     * HU19 - Replaces the student identifier of the given appeals with the code their attempts received.
     *
     * <p>La apelacion llega a la evaluacion por {@code manual_correction_id}: si conservara el id original,
     * el alumno anonimizado se podria cruzar con su nota (HU19-CA3). Es nativo porque la columna es
     * {@code updatable = false} en la entidad: el alumno de una apelacion no cambia por ningun otro camino.
     * No filtra {@code deleted_at}, igual que el reemplazo de los intentos, ni toca ninguna fecha (D11).</p>
     *
     * @param ids           the appeals, already limited to the ADMIN's organization
     * @param anonymousCode el codigo que ya recibieron sus intentos
     * @return cuantas apelaciones cambiaron
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update teoricos.grade_appeal set student_id = :anonymousCode where id in (:ids)",
            nativeQuery = true)
    int replaceStudentIdOf(@Param("ids") Collection<UUID> ids, @Param("anonymousCode") String anonymousCode);

    /**
     * HU19 - Replaces the student identifier in the appeals of one organization.
     *
     * @param organizationId the ADMIN's organization
     * @param studentId      the original student identifier
     * @param anonymousCode  the code their attempts already received
     * @return how many appeals changed
     */
    default int replaceStudentId(UUID organizationId, String studentId, String anonymousCode) {
        final List<UUID> ids = findIdsOfStudent(organizationId, studentId);
        return ids.isEmpty() ? 0 : replaceStudentIdOf(ids, anonymousCode);
    }

    /**
     * HU19 - Los alumnos del lote que todavia tienen alguna apelacion con su identificador original. Es parte
     * de la verificacion final de la anonimizacion, junto con {@code DraftAttemptRepository#stillPresent}.
     *
     * @param organizationId HU112: the ADMIN's organization; appeals of another organization are never read
     * @param studentIds los alumnos del lote, con su identificador original
     * @return los que todavia aparecen en alguna apelacion, sin repetir
     */
    @Query("select distinct a.studentId from GradeAppealEntity a, ManualCorrectionEntity mc, "
            + "EvaluationItemEntity ei, ContentItemEntity ci where a.studentId in :studentIds "
            + "and mc.id = a.manualCorrectionId and ei.id = mc.evaluationItemId and ci.id = ei.contentItemId "
            + "and ci.content.organizationId = :organizationId")
    List<String> stillPresent(@Param(ORGANIZATION) UUID organizationId,
                              @Param(DraftAttemptRepository.STUDENT_IDS) Collection<String> studentIds);

    /**
     * Lista apelaciones pendientes del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param pending estado pendiente
     * @return apelaciones anonimas
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository$PendingAppealRow("
            + "a.id, mc.id, ci.content.id, ci.content.challengeId, ci.points, ci.itemVersion.id, ci.itemVersion.statement, "
            + "ci.itemVersion.payload, e.answersSnapshot, ci.content.gradeScale, a.reason, a.previousPoints, "
            + "a.createdAt) "
            + PENDING_OF_COURSE
            + "order by a.createdAt asc, a.id asc")
    List<PendingAppealRow> findPendingInCourse(@Param(ORGANIZATION) UUID organizationId,
                                         @Param(COHORT) UUID cohortId, @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Cuenta apelaciones pendientes del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param pending estado pendiente
     * @return cantidad pendiente
     */
    @Query(COUNT_APPEALS + PENDING_OF_COURSE)
    long countPendingInCourse(@Param(ORGANIZATION) UUID organizationId,
                                         @Param(COHORT) UUID cohortId, @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Resumen de entregas: las apelaciones pendientes del curso, por desafio, con los mismos filtros que
     * {@link #countPendingInCourse}.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param pending estado pendiente
     * @return una fila por desafio con apelaciones pendientes
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ChallengeTotal(ci.content.challengeId, count(a)) "
            + PENDING_OF_COURSE + "group by ci.content.challengeId")
    List<ChallengeTotal> countPendingInCourseByChallenge(@Param(ORGANIZATION) UUID organizationId,
                                         @Param(COHORT) UUID cohortId, @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Cuenta apelaciones pendientes de una version del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param contentId version
     * @param pending estado pendiente
     * @return cantidad pendiente
     */
    @Query(COUNT_APPEALS + PENDING_OF_COURSE + "and ci.content.id = :contentId")
    long countPendingInCourseContent(@Param(ORGANIZATION) UUID organizationId,
                                         @Param(COHORT) UUID cohortId, @Param("contentId") UUID contentId,
                               @Param(PENDING_PARAM) AppealStatus pending);

    /**
     * Cuenta apelaciones pendientes del curso en todas las versiones de un desafio.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param challengeId desafio del motor
     * @param pending estado pendiente
     * @return cantidad pendiente
     */
    @Query(COUNT_APPEALS + PENDING_OF_COURSE + "and ci.content.challengeId = :challengeId")
    long countPendingInCourseChallenge(@Param(ORGANIZATION) UUID organizationId,
                                       @Param(COHORT) UUID cohortId, @Param("challengeId") UUID challengeId,
                                       @Param(PENDING_PARAM) AppealStatus pending);
}
