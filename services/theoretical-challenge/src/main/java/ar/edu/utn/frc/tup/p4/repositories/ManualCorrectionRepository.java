package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de la cola de correccion manual (HU36). Lo pendiente lo decide HU33: una
 * pregunta espera mientras su {@code evaluation_item} esta en {@code PENDING}.
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface ManualCorrectionRepository extends NoDeleteRepository<ManualCorrectionEntity, UUID> {

    /** Fragmentos compartidos por consultas de cola y rectificacion. */
    String BASE_QUEUE_JOINS = "from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, ContentItemEntity ci "
            + "where ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ci.id = ei.contentItemId ";
    /** Cruces de respuestas asentadas y rectificaciones masivas. */
    String SETTLED_JOINS = "from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentItemEntity ci join ci.content c join ci.itemVersion v join v.item item "
            + "where ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ci.id = ei.contentItemId ";
    /** Estados pendientes para las consultas de cola. */
    String PENDING_STATES = "and ei.status = '" + EvaluationStatus.PENDING + "' and e.status = '"
            + EvaluationStatus.PENDING + "' ";
    /** Estados pendientes y finales para la cola ampliada. */
    String GRADED_STATES = "and ei.status in ('" + EvaluationStatus.PENDING + "', '" + EvaluationStatus.FINAL
            + "') and e.status in ('" + EvaluationStatus.PENDING + "', '" + EvaluationStatus.FINAL + "') ";
    /** Filtros que comparten las respuestas asentadas. */
    String SETTLED_FILTER = "and ei.pointsObtained is not null and v.type in :types ";
    /** Bajas comunes de correcciones y entregas. */
    String ACTIVE_CORRECTIONS = "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null ";
    /** Orden estable de la cola. */
    String QUEUE_ORDER = "order by mc.createdAt asc, mc.id asc";
    /** Nombre del parametro de identificadores. */
    String IDS = "ids";
    /** Nombre del parametro de contenido. */
    String CONTENT_ID = "contentId";
    /** Nombre del parametro de tipos. */
    String TYPES = "types";
    /** Nombre del parametro de cohorte. */
    String COHORT_ID = "cohortId";

    /** Parametro con la organizacion de quien consulta (HU112). */
    String ORGANIZATION_ID = "organizationId";

    /** Los cruces de la cola y del profesor dueno del contenido, comunes a todas sus consultas. */
    String QUEUE_JOINS = BASE_QUEUE_JOINS
            + "and ci.content.authorId = :teacherId and ci.content.courseCohortId is null "
            + "and ci.content.organizationId = :organizationId ";

    /** Cruces de la cola del curso autorizado. */
    String COURSE_QUEUE_JOINS = BASE_QUEUE_JOINS
            + "and ci.content.courseCohortId = :cohortId and ci.content.organizationId = :organizationId ";

    /**
     * El corte real de una entrega en la cola: HU96 {@code finalize_at} si el profesor tiene plazo propio (siempre
     * igual o anterior a {@code correction_due_at}), si no el vencimiento de la HU82. Lo comparten la cola y el
     * resumen de cohorte (issue #169), para que lo que vence pronto sea lo que sale de la cola.
     */
    String EFFECTIVE_DUE_AT = "coalesce(e.finalizeAt, e.correctionDueAt)";

    /**
     * Las bajas logicas y el corte de vencimiento, comunes a la cola de siempre y a la que trae las corregidas
     * (HU123): si cambia el corte, cambia en las dos.
     */
    String QUEUE_STILL_OPEN = ACTIVE_CORRECTIONS
            + "and ci.deletedAt is null and ci.content.deletedAt is null "
            // HU82: lo vencido sale de la cola apenas vence, sin esperar al barrido. HU96: para una entrega
            // con plazo propio del profesor, el corte es finalize_at, el mismo que aplica ManualGradingService.
            + "and (" + EFFECTIVE_DUE_AT + " is null "
            + "or " + EFFECTIVE_DUE_AT + " > :now) ";

    /** Los cruces y filtros que comparten la cola y su conteo, para que el numero coincida con la lista. */
    String PENDING_FROM = QUEUE_JOINS + PENDING_STATES + QUEUE_STILL_OPEN;

    /**
     * HU123: lo mismo que {@link #PENDING_FROM}, pero tambien con las respuestas ya corregidas (detalle y evaluacion
     * en {@code FINAL}). Solo cambia el conjunto de estados.
     */
    String QUEUE_WITH_GRADED_FROM = QUEUE_JOINS + GRADED_STATES + QUEUE_STILL_OPEN;

    /** Pendientes del curso con el mismo corte de vencimiento. */
    String PENDING_IN_COURSE_FROM = COURSE_QUEUE_JOINS + PENDING_STATES + QUEUE_STILL_OPEN;

    /** Cola ampliada del curso. */
    String COURSE_QUEUE_WITH_GRADED_FROM = COURSE_QUEUE_JOINS + GRADED_STATES + QUEUE_STILL_OPEN;

    /** La fila de la cola, la misma para la de siempre y para la que trae las corregidas (HU123). */
    String PENDING_ROW_SELECT = "select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$PendingRow("
            + "mc.id, ci.content.id, ci.content.challengeId, ci.points, ci.itemVersion.id, ci.itemVersion.statement, "
            + "ci.itemVersion.payload, ci.itemVersion.criterion, e.answersSnapshot, ci.content.gradeScale, "
            + "e.correctionDueAt, (select count(f) from IntegrityFlagEntity f where f.attemptId = e.deliveryId "
            + "and f.itemVersionId = ci.itemVersion.id and f.status in ('OPEN','CONTACTED') "
            + "and f.deletedAt is null), e.studentId) ";

    /** El nombre del parametro con el instante de la consulta, que comparten varias consultas. */
    String NOW = "now";
    /** El nombre del parametro con el identificador del profesor del gateway. */
    String TEACHER_ID = "teacherId";


    /** El origen comun a las dos consultas: la copia del contenido y, si existe, el item del banco. */
    String ORIGIN_SOURCES = "EvaluationItemEntity ei, ContentItemEntity ci join ci.itemVersion v join v.item item "
            + "left join ItemEntity bank on bank.id = item.sourceItemId ";

    /**
     * HU108 - El origen del generador solo cuenta si la pregunta vino del generador. Una importada desde un archivo
     * tambien tiene pedido, posicion y (desde HU111) cohorte, pero su pedido se calcula del contenido y Tema 07 no
     * lo conoce: para HU91 es una pregunta sin origen, que se sugiere por enunciado si tiene cohorte de curso
     * (HU111); {@code ai_correction} (HU123) solo decide si esa sugerencia es con IA o sin IA. Cada columna del
     * origen se arma con este prefijo y cierra con {@code end}.
     */
    String FROM_THE_GENERATOR = "case when coalesce(bank.originSource, item.originSource) = "
            + "ar.edu.utn.frc.tup.p4.models.ItemOriginSource.GENERATOR then ";

    /**
     * El origen se toma del banco si la version es una copia, y si no del item mismo. La ultima columna es la
     * cohorte del curso del item (HU111), distinta de la del generador: sirve para pedir la sugerencia por
     * enunciado cuando la pregunta no vino del generador (HU123).
     */
    String ORIGIN_COLUMNS = FROM_THE_GENERATOR + "coalesce(bank.originGenerationRequestId, item.originGenerationRequestId) end, "
            + FROM_THE_GENERATOR + "coalesce(bank.originPosition, item.originPosition) end, "
            + FROM_THE_GENERATOR + "coalesce(bank.originCourseCohortId, item.originCourseCohortId) end, "
            + "coalesce(bank.courseCohortId, item.courseCohortId)";

    /**
     * HU123 - La marca {@code ai_correction} de la version con la que se corrige la respuesta, y no de la compuesta:
     * es la misma regla de {@code ItemVersionEntity.gradingVersion()}, la que lee el motor al corregir
     * ({@code ManualCorrectionService}). Una copia de HU50 ({@code source_item_id} no nulo) sigue a su ultima version
     * no dada de baja, porque el profesor puede editar la pregunta dentro del cuestionario; si no es una copia, o si
     * todas las versiones de la copia estan dadas de baja ({@code orElse(this)}), es la de la version {@code v}.
     * El resto de las columnas del origen sigue siendo una lectura historica de {@code v}.
     */
    String GRADING_AI_CORRECTION = "case when item.sourceItemId is null then v.aiCorrection else coalesce("
            + "(select gv.aiCorrection from ItemVersionEntity gv where gv.item.id = item.id and gv.deletedAt is null "
            + "and gv.versionNumber = (select max(mv.versionNumber) from ItemVersionEntity mv "
            + "where mv.item.id = item.id and mv.deletedAt is null)), v.aiCorrection) end";

    /** Lo que sigue esperando sugerencia y todavia sirve pedirla: pendiente, sin vencer y nada dado de baja. */
    String AWAITING_SUGGESTION = "mc.suggestionStatus = :requested "
            + "and ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ci.id = ei.contentItemId "
            + "and ei.status = '" + EvaluationStatus.PENDING + "' and e.status = '" + EvaluationStatus.PENDING + "' "
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null and ci.deletedAt is null "
            + "and ci.content.deletedAt is null "
            + "and (e.correctionDueAt is null or e.correctionDueAt > :now) ";

    /**
     * Re-analisis - Lo que sigue esperando un re-analisis y todavia sirve pedirlo: los mismos filtros que la
     * sugerencia (pendiente, sin nota y nada dado de baja) y ademas sin traspaso a la IA (HU96). Review PR #209: el
     * corte es {@link #EFFECTIVE_DUE_AT}, el mismo que aplica el pedido al validar ({@code teacherCutoff}).
     */
    String AWAITING_REANALYSIS = "mc.reanalysisStatus = :reanalysis and mc.handedToAiAt is null "
            + "and ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ci.id = ei.contentItemId "
            + "and ei.status = '" + EvaluationStatus.PENDING + "' and e.status = '" + EvaluationStatus.PENDING + "' "
            + "and ei.pointsObtained is null "
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null and ci.deletedAt is null "
            + "and ci.content.deletedAt is null "
            + "and (" + EFFECTIVE_DUE_AT + " is null or " + EFFECTIVE_DUE_AT + " > :now) ";

    /**
     * Review PR #209 - La respuesta del re-analisis todavia lo espera: los filtros de {@link #AWAITING_REANALYSIS}
     * sobre las filas propias de una subconsulta, para descartar en bloque lo que no los cumple.
     */
    String STILL_AWAITS_REANALYSIS = "select ei2.id from EvaluationItemEntity ei2, EvaluationEntity e2, ContentItemEntity ci2 "
            + "where ei2.id = mc.evaluationItemId and e2.id = ei2.evaluationId and ci2.id = ei2.contentItemId "
            + "and ei2.status = '" + EvaluationStatus.PENDING + "' and e2.status = '" + EvaluationStatus.PENDING + "' "
            + "and ei2.pointsObtained is null and ei2.deletedAt is null and e2.deletedAt is null "
            + "and ci2.deletedAt is null and ci2.content.deletedAt is null "
            + "and (coalesce(e2.finalizeAt, e2.correctionDueAt) is null "
            + "or coalesce(e2.finalizeAt, e2.correctionDueAt) > :now)";

    /** El nombre del parametro con el estado del re-analisis. */
    String REANALYSIS = "reanalysis";

    /** El nombre del parametro con el instante desde el que se puede reintentar. */
    String RETRY_AFTER = "retryAfter";

    /** HU96: los cruces y filtros de las respuestas que siguen esperando nota, para el barrido de avisos. */
    String HANDOFF_FROM = "from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, ContentEntity c, "
            + "ContentItemEntity ci "
            + "where ei.id = mc.evaluationItemId and e.id = ei.evaluationId and c.id = e.contentId and ci.id = ei.contentItemId "
            + "and ei.status = '" + EvaluationStatus.PENDING + "' and e.status = '" + EvaluationStatus.PENDING + "' "
            + "and c.organizationId = :organizationId "
            // Los mismos filtros de baja logica que la cola (PENDING_FROM): lo que no se ve no se avisa.
            + "and mc.deletedAt is null and ei.deletedAt is null and e.deletedAt is null and c.deletedAt is null "
            + "and ci.deletedAt is null ";

    /** HU96: lo que el barrido de avisos necesita de cada respuesta, para agruparla y volver a mirarla. */
    String HANDOFF_ROW = "select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$HandoffRow("
            + "mc.id, e.id, c.id, c.challengeId, c.authorId, c.organizationId) ";

    /**
     * Una fila de la cola ya cruzada con su pregunta y la entrega, lista para armar la
     * respuesta. D25: lleva al alumno de la entrega; la cola ya no es a ciegas.
     *
     * @param id             la respuesta a corregir
     * @param contentId      el contenido
     * @param challengeId    HU123: el desafio del motor al que pertenece el contenido (HU64)
     * @param points         lo que vale la pregunta en el contenido
     * @param itemVersionId  la version de la pregunta, para ubicar la respuesta en el snapshot
     * @param statement      el enunciado
     * @param payload        el payload de la pregunta, con la consigna
     * @param criterion      el criterio de la pregunta, con la rubrica
     * @param answersSnapshot las respuestas congeladas de la entrega
     * @param gradeScale     la escala en la que el profesor carga y lee las notas del contenido (HU71)
     * @param correctionDueAt HU82: hasta cuando se puede corregir; no se expone, solo dice si vence pronto
     * @param integrityFlags HU115: alertas OPEN o CONTACTED de la pregunta en esta evaluacion
     * @param studentId      D25: el alumno de la entrega (D22); null solo en un despacho del motor sin borrador
     */
    record PendingRow(UUID id, UUID contentId, UUID challengeId, BigDecimal points, Long itemVersionId, String statement,
                      String payload, String criterion, String answersSnapshot, Integer gradeScale,
                      Instant correctionDueAt, long integrityFlags, String studentId) {
    }

    /**
     * Lo pendiente de los contenidos de un profesor, de lo mas viejo a lo mas nuevo. Filtra la baja
     * logica de la entrada, del detalle, de la evaluacion, de la pregunta del contenido y del contenido;
     * no la de la version de la pregunta, que un contenido ya compuesto sigue usando aunque se de de
     * baja (HU11).
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el profesor que trajo el gateway
     * @param now       el instante de la consulta: lo que ya vencio no entra (HU82)
     * @return una fila por pregunta pendiente; el desempate es el id, para que el orden no cambie
     *         entre dos pedidos
     */
    @Query(PENDING_ROW_SELECT
            + PENDING_FROM
            + QUEUE_ORDER)
    List<PendingRow> findPendingOf(@Param(ORGANIZATION_ID) UUID organizationId, @Param(TEACHER_ID) String teacherId,
                                   @Param(NOW) Instant now);

    /**
     * HU123: la cola con las respuestas ya corregidas en su lugar, en el mismo orden que {@link #findPendingOf}, para
     * que el profesor vea su avance y cada respuesta conserve su numero. D25: lleva al alumno de cada entrega.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el profesor que trajo el gateway
     * @param now       el instante de la consulta: lo que ya vencio no entra (HU82)
     * @return una fila por pregunta abierta, corregida o no
     */
    @Query(PENDING_ROW_SELECT
            + QUEUE_WITH_GRADED_FROM
            + QUEUE_ORDER)
    List<PendingRow> findQueueWithGradedOf(@Param(ORGANIZATION_ID) UUID organizationId,
                                           @Param(TEACHER_ID) String teacherId, @Param(NOW) Instant now);

    /**
     * HU123: la nota actual de una respuesta de la cola.
     *
     * @param id             la respuesta
     * @param pointsObtained la nota, de 0 al puntaje de la pregunta en el contenido, o {@code null} si espera nota
     */
    record ScoreRow(UUID id, BigDecimal pointsObtained) {
    }

    /**
     * HU123: la nota actual de cada respuesta de la cola.
     *
     * @param ids las respuestas
     * @return una fila por respuesta que existe
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$ScoreRow(mc.id, ei.pointsObtained) "
            + "from ManualCorrectionEntity mc, EvaluationItemEntity ei "
            + "where mc.id in :ids and ei.id = mc.evaluationItemId and mc.deletedAt is null and ei.deletedAt is null")
    List<ScoreRow> findScoresOf(@Param(IDS) Collection<UUID> ids);

    /**
     * Cuantas respuestas esperan nota en un contenido de un profesor (HU36, extra).
     *
     * @param contentId el contenido
     * @param challengeId HU123: el desafio del motor al que pertenece el contenido (HU64)
     * @param pending   cuantas preguntas esperan correccion
     * @param nextDueAt HU82: el vencimiento mas proximo del contenido, o {@code null}
     * @param nextTeacherDueAt  HU96: el plazo del profesor mas proximo, o {@code null}
     * @param nextEditableUntil HU96: el corte de edicion mas proximo, o {@code null}
     */
    record PendingCount(UUID contentId, UUID challengeId, long pending, Instant nextDueAt,
                        Instant nextTeacherDueAt, Instant nextEditableUntil) {

        /**
         * Un conteo sin los plazos de la HU96.
         *
         * @param content   el contenido
         * @param challenge el desafio del contenido
         * @param count     cuantas preguntas esperan
         * @param dueAt     el vencimiento mas proximo, o {@code null}
         */
        public PendingCount(final UUID content, final UUID challenge, final long count, final Instant dueAt) {
            this(content, challenge, count, dueAt, null, null);
        }
    }

    /**
     * El conteo de pendientes por contenido del profesor, con los mismos filtros que la cola.
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el profesor que trajo el gateway
     * @param now       el instante de la consulta: lo que ya vencio no se cuenta (HU82)
     * @return una fila por contenido con pendientes, el que mas espera primero
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$PendingCount("
            + "ci.content.id, ci.content.challengeId, count(mc), min(e.correctionDueAt), min(e.teacherDueAt), "
            + "min(coalesce(e.finalizeAt, e.correctionDueAt))) "
            + PENDING_FROM
            + "group by ci.content.id, ci.content.challengeId order by min(mc.createdAt) asc, ci.content.id asc")
    List<PendingCount> countPendingOf(@Param("organizationId") UUID organizationId,
                                      @Param(TEACHER_ID) String teacherId, @Param(NOW) Instant now);

    /**
     * A que evaluacion y pregunta apunta un id de la cola, de quien es el contenido y que nota tiene.
     *
     * @param evaluationId   la evaluacion, para {@code ManualGradingService.recordScore}
     * @param contentItemId  la fila de {@code content_items}, para el mismo metodo
     * @param authorId       el profesor dueno del contenido
     * @param pointsObtained el puntaje actual de la pregunta (null si esta pendiente)
     */
    record Target(UUID evaluationId, Long contentItemId, String authorId, BigDecimal pointsObtained) {

        /**
         * Constructor de compatibilidad para instancias sin puntaje previo.
         *
         * @param evalId    la evaluacion
         * @param itemId    la pregunta del contenido
         * @param teacherId el profesor dueno del contenido
         */
        public Target(final UUID evalId, final Long itemId, final String teacherId) {
            this(evalId, itemId, teacherId, null);
        }
    }

    /**
     * Resuelve el id anonimo de la cola sin cargar la entrada, para leerla recien despues de que
     * HU33 bloquee la evaluacion.
     *
     * @param id la respuesta a corregir
     * @return la evaluacion, la pregunta, el dueno y la nota actual, si la entrada existe y nada esta dado de baja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$Target("
            + "ei.evaluationId, ei.contentItemId, ci.content.authorId, ei.pointsObtained) "
            + "from ManualCorrectionEntity mc, EvaluationItemEntity ei, ContentItemEntity ci "
            + "where mc.id = :id and ei.id = mc.evaluationItemId and ci.id = ei.contentItemId "
            + "and mc.deletedAt is null and ei.deletedAt is null and ci.deletedAt is null "
            + "and ci.content.deletedAt is null")
    Optional<Target> findTarget(@Param("id") UUID id);

    /**
     * HU112 - The organization of a correction, inherited from the content of its evaluation. It does not
     * filter deleted rows: the comparison is only about who owns the row, the services decide if it is alive.
     *
     * @param id the correction
     * @return its organization, or empty if the correction does not exist
     */
    @Query("select c.organizationId from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentEntity c where mc.id = :id and ei.id = mc.evaluationItemId and e.id = ei.evaluationId "
            + "and c.id = e.contentId")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /**
     * HU91 (D2) - El origen y la cohorte del generador de la pregunta de una respuesta. Desde HU50 el
     * contenido apunta a una copia sin origen: el origen se lee del item del banco del que salio
     * ({@code source_item_id}), y si la version no es una copia, del item mismo.
     *
     * @param evaluationItemId    la fila de {@code evaluation_item}
     * @param type                el tipo de la pregunta: solo las abiertas piden sugerencia
     * @param generationRequestId el pedido de generacion de Tema 07, o {@code null}
     * @param position            la posicion en el borrador, o {@code null}
     * @param courseCohortId      la cohorte del pedido (D1), o {@code null}
     * @param itemCourseCohortId  la cohorte del curso del item (HU111), o {@code null}; para pedir por enunciado (HU123)
     */
    record SuggestionOrigin(Long evaluationItemId, ItemType type, UUID generationRequestId, Integer position,
                            UUID courseCohortId, UUID itemCourseCohortId) {

        /**
         * Si se le puede pedir la sugerencia al Tema 07: el origen completo y su cohorte.
         *
         * @return {@code false} para las cargadas a mano y las importadas antes de HU91 (D3)
         */
        public boolean comesFromTheGenerator() {
            return generationRequestId != null && position != null && courseCohortId != null;
        }

        /**
         * HU123 - Si, sin venir del generador, tiene cohorte de curso (HU111) para pedir la sugerencia por enunciado.
         *
         * @return {@code true} si hay cohorte de curso del item
         */
        public boolean hasCourseCohort() {
            return itemCourseCohortId != null;
        }
    }

    /**
     * HU91 (#10479) - El origen de las respuestas que una entrega acaba de encolar. Es una lectura historica
     * (AGENTS 6.4): no se filtra la baja de la version ni del item del banco, que la entrega sigue usando.
     *
     * @param evaluationItemIds las filas encoladas
     * @return una fila por cada una
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$SuggestionOrigin("
            + "ei.id, v.type, " + ORIGIN_COLUMNS + ") "
            + "from " + ORIGIN_SOURCES
            + "where ci.id = ei.contentItemId and ei.id in :ids")
    List<SuggestionOrigin> findSuggestionOrigins(@Param(IDS) Collection<Long> evaluationItemIds);

    /**
     * HU91 (#10479) - Las respuestas a las que el barrido les tiene que pedir la sugerencia: primero las
     * que nunca se intentaron y despues las que se intentaron hace mas. Una intentada hace menos de
     * {@code retryAfter} espera a otra vuelta, asi una que falla siempre no tapa a las demas.
     *
     * @param organizationId organizacion del contenido
     * @param requested  siempre {@link SuggestionStatus#REQUESTED}
     * @param now        el instante del barrido: lo vencido no se pide (HU82)
     * @param retryAfter desde cuando un intento anterior permite reintentar
     * @param page       el tamano del lote
     * @return los ids de la cola
     */
    @Query("select mc.id from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentItemEntity ci where " + AWAITING_SUGGESTION
            + "and ci.content.organizationId = :organizationId "
            + "and (mc.suggestionAttemptedAt is null or mc.suggestionAttemptedAt <= :retryAfter) "
            + "order by mc.suggestionAttemptedAt asc nulls first, mc.suggestionRequestedAt asc, mc.id asc")
    List<UUID> findAwaitingSuggestion(@Param("organizationId") UUID organizationId,
                                      @Param("requested") SuggestionStatus requested, @Param(NOW) Instant now,
                                      @Param("retryAfter") Instant retryAfter, Pageable page);

    /**
     * COR-08: reclama un intento antes del HTTP sin mantener el bloqueo durante la llamada.
     * @param id respuesta de la cola
     * @param requested estado esperado
     * @param now inicio del lease
     * @param retryAfter ultimo intento que permite reclamar de nuevo
     * @return uno si este worker obtuvo el lease, cero si otro lo reclamo o ya no espera
     */
    @Modifying
    @Query("update ManualCorrectionEntity mc set mc.suggestionAttemptedAt = :now "
            + "where mc.id = :id and mc.suggestionStatus = :requested and mc.deletedAt is null "
            + "and (mc.suggestionAttemptedAt is null or mc.suggestionAttemptedAt <= :retryAfter)")
    int claimSuggestion(@Param("id") UUID id, @Param("requested") SuggestionStatus requested,
                         @Param(NOW) Instant now, @Param("retryAfter") Instant retryAfter);

    /**
     * HU91 (#10479) - Todo lo que hace falta para pedir la sugerencia de una respuesta, sin ningun dato del
     * alumno (HU91-CA4).
     *
     * @param id                  la respuesta de la cola
     * @param evaluationId        la evaluacion, para bloquearla al guardar
     * @param evaluationItemId    la fila de {@code evaluation_item}, de la que sale la clave
     * @param requestedAt         desde cuando se pide
     * @param itemVersionId       la version vista, para ubicar la respuesta en el snapshot
     * @param statement           el enunciado que vio el alumno
     * @param criterion           el criterio de la version vista, con la rubrica
     * @param answersSnapshot     las respuestas congeladas de la entrega
     * @param generationRequestId el pedido de generacion de Tema 07, o {@code null}
     * @param position            la posicion en el borrador, o {@code null}
     * @param courseCohortId      la cohorte del pedido, o {@code null}
     * @param itemCourseCohortId  la cohorte del curso del item (HU111), o {@code null}; ruta del pedido por enunciado (HU123)
     * @param organizationId      HU112: organization of the persisted content, sent as {@code organization_id}
     * @param aiCorrection        HU123: si el profesor pidio la correccion con IA de la pregunta, en la version con la
     *                            que se corrige ({@link #GRADING_AI_CORRECTION}); sin ella se pide solo sin IA
     */
    record SuggestionSource(UUID id, UUID evaluationId, Long evaluationItemId, Instant requestedAt,
                            Long itemVersionId, String statement, String criterion, String answersSnapshot,
                            UUID generationRequestId, Integer position, UUID courseCohortId, UUID itemCourseCohortId,
                            UUID organizationId, boolean aiCorrection) {
    }

    /**
     * HU91 (#10479) - Lo que hace falta para pedir la sugerencia de una respuesta que la sigue esperando.
     *
     * @param id        la respuesta de la cola
     * @param requested siempre {@link SuggestionStatus#REQUESTED}
     * @param now       el instante del pedido
     * @return vacio si ya no espera sugerencia: se corrigio, vencio o se dio de baja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$SuggestionSource("
            + "mc.id, e.id, ei.id, mc.suggestionRequestedAt, v.id, v.statement, v.criterion, e.answersSnapshot, "
            + ORIGIN_COLUMNS + ", ci.content.organizationId, " + GRADING_AI_CORRECTION + ") "
            + "from ManualCorrectionEntity mc, EvaluationEntity e, " + ORIGIN_SOURCES
            + "where mc.id = :id and " + AWAITING_SUGGESTION)
    Optional<SuggestionSource> findSuggestionSource(@Param("id") UUID id,
                                                    @Param("requested") SuggestionStatus requested,
                                                    @Param(NOW) Instant now);

    /**
     * llm 4.109.0 - Lo que el profesor dejo para el corrector sin IA del Tema 07: los terminos clave de la pregunta
     * del cuestionario y su revision (entra en la clave del pedido).
     *
     * @param keyTerms los terminos con sus sinonimos, en JSON, o {@code null}
     * @param revision la revision de los terminos; 0 si nunca cambiaron
     */
    record CorrectorInputs(String keyTerms, int revision) {
    }

    /**
     * llm 4.109.0 - Lo que el profesor dejo para el corrector sin IA, de la pregunta de una respuesta.
     *
     * @param evaluationItemId la fila de {@code evaluation_item} de la respuesta
     * @return vacio si la respuesta ya no existe
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$CorrectorInputs("
            + "ci.keyTerms, ci.keyTermsRevision) "
            + "from EvaluationItemEntity ei, ContentItemEntity ci where ei.id = :evaluationItemId "
            + "and ci.id = ei.contentItemId")
    Optional<CorrectorInputs> findCorrectorInputs(@Param("evaluationItemId") Long evaluationItemId);

    /**
     * llm 4.109.0 - Las respuestas de esas preguntas del cuestionario a las que conviene pedirles de nuevo la
     * sugerencia porque cambiaron los terminos: las que siguen esperando al profesor (sin nota y
     * sin vencer) y ya tenian, pedian o no consiguieron una sugerencia. Las que tienen nota no cambian.
     *
     * @param contentItemIds las preguntas del cuestionario
     * @param statuses       los estados de sugerencia que se vuelven a pedir
     * @param now            el instante: lo vencido no se pide (HU82, HU96)
     * @return las correcciones
     */
    @Query("select mc from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e "
            + "where ei.id = mc.evaluationItemId and e.id = ei.evaluationId and ei.contentItemId in :contentItemIds "
            + PENDING_STATES + ACTIVE_CORRECTIONS + "and ei.pointsObtained is null "
            + "and (" + EFFECTIVE_DUE_AT + " is null or " + EFFECTIVE_DUE_AT + " > :now) "
            + "and mc.suggestionStatus in :statuses")
    List<ManualCorrectionEntity> findToSuggestAgain(@Param("contentItemIds") Collection<Long> contentItemIds,
                                                   @Param("statuses") Collection<SuggestionStatus> statuses,
                                                   @Param(NOW) Instant now);

    /**
     * Re-analisis - Los re-analisis que el barrido tiene que pedir, con el mismo orden y la misma espera entre
     * reintentos que {@link #findAwaitingSuggestion}.
     *
     * @param organizationId organizacion del contenido
     * @param reanalysis     siempre {@link ReanalysisStatus#REQUESTED}
     * @param now            el instante del barrido: lo vencido no se pide (HU82)
     * @param retryAfter     desde cuando un intento anterior permite reintentar
     * @param page           el tamano del lote
     * @return los ids de la cola
     */
    @Query("select mc.id from ManualCorrectionEntity mc, EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentItemEntity ci where " + AWAITING_REANALYSIS
            + "and ci.content.organizationId = :organizationId "
            + "and (mc.reanalysisAttemptedAt is null or mc.reanalysisAttemptedAt <= :retryAfter) "
            + "order by mc.reanalysisAttemptedAt asc nulls first, mc.reanalysisRequestedAt asc, mc.id asc")
    List<UUID> findAwaitingReanalysis(@Param(ORGANIZATION_ID) UUID organizationId,
                                      @Param(REANALYSIS) ReanalysisStatus reanalysis, @Param(NOW) Instant now,
                                      @Param(RETRY_AFTER) Instant retryAfter, Pageable page);

    /**
     * Re-analisis - Reclama un intento antes del HTTP, como {@link #claimSuggestion}: dos barridos no piden el mismo
     * re-analisis a la vez.
     *
     * @param id         respuesta de la cola
     * @param reanalysis estado esperado
     * @param now        inicio del lease
     * @param retryAfter ultimo intento que permite reclamar de nuevo
     * @return uno si este barrido obtuvo el lease, cero si otro lo reclamo o ya no espera
     */
    @Modifying
    @Query("update ManualCorrectionEntity mc set mc.reanalysisAttemptedAt = :now "
            + "where mc.id = :id and mc.reanalysisStatus = :reanalysis and mc.deletedAt is null "
            + "and (mc.reanalysisAttemptedAt is null or mc.reanalysisAttemptedAt <= :retryAfter)")
    int claimReanalysis(@Param("id") UUID id, @Param(REANALYSIS) ReanalysisStatus reanalysis,
                        @Param(NOW) Instant now, @Param(RETRY_AFTER) Instant retryAfter);

    /**
     * Review PR #209 - Descarta los re-analisis en curso de una organizacion cuya respuesta dejo de esperar (tiene
     * nota, vencio, paso a la IA o se dio de baja) sin pasar por el guardado del barrido, que la consulta ya no la
     * devuelve. Borra tambien la aclaracion del profesor, que ya no se va a mandar. La cuenta queda: ese pedido ya
     * uso su clave.
     *
     * @param organizationId la organizacion del barrido
     * @param reanalysis     siempre {@link ReanalysisStatus#REQUESTED}
     * @param now            el instante del barrido
     * @return cuantos se descartaron
     */
    @Modifying
    @Query("update ManualCorrectionEntity mc set mc.reanalysisStatus = null, mc.reanalysisContext = null "
            + "where mc.reanalysisStatus = :reanalysis and mc.deletedAt is null "
            + "and mc.evaluationItemId in (select oi.id from EvaluationItemEntity oi, EvaluationEntity oe, ContentEntity oc "
            + "where oe.id = oi.evaluationId and oc.id = oe.contentId and oc.organizationId = :organizationId) "
            + "and (mc.handedToAiAt is not null or not exists (" + STILL_AWAITS_REANALYSIS + "))")
    int discardStaleReanalyses(@Param(ORGANIZATION_ID) UUID organizationId,
                               @Param(REANALYSIS) ReanalysisStatus reanalysis, @Param(NOW) Instant now);

    /**
     * Re-analisis - Lo mismo que {@link #findSuggestionSource} para una respuesta que espera un re-analisis, sin
     * mirar el estado de la sugerencia: la anterior sigue guardada mientras tanto. {@code requestedAt} es el pedido
     * del re-analisis.
     *
     * @param id         la respuesta de la cola
     * @param reanalysis siempre {@link ReanalysisStatus#REQUESTED}
     * @param now        el instante del pedido
     * @return vacio si ya no espera el re-analisis: se corrigio, vencio, paso a la IA o se dio de baja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$SuggestionSource("
            + "mc.id, e.id, ei.id, mc.reanalysisRequestedAt, v.id, v.statement, v.criterion, e.answersSnapshot, "
            + ORIGIN_COLUMNS + ", ci.content.organizationId, " + GRADING_AI_CORRECTION + ") "
            + "from ManualCorrectionEntity mc, EvaluationEntity e, " + ORIGIN_SOURCES
            + "where mc.id = :id and " + AWAITING_REANALYSIS)
    Optional<SuggestionSource> findReanalysisSource(@Param("id") UUID id,
                                                    @Param(REANALYSIS) ReanalysisStatus reanalysis,
                                                    @Param(NOW) Instant now);

    /**
     * Re-analisis - La marca {@code ai_correction} con la que se corrige la respuesta ({@link #GRADING_AI_CORRECTION}),
     * la misma que lee el pedido al Tema 07. Es una lectura historica de la version vista: no filtra su baja.
     *
     * @param id la respuesta de la cola
     * @return la marca, o vacio si la respuesta no existe
     */
    @Query("select " + GRADING_AI_CORRECTION + " from ManualCorrectionEntity mc, " + ORIGIN_SOURCES
            + "where mc.id = :id and ei.id = mc.evaluationItemId and ci.id = ei.contentItemId")
    Optional<Boolean> findGradingAiCorrection(@Param("id") UUID id);

    /**
     * HU96 - Una respuesta que cruzo un umbral del barrido de avisos, sin ningun dato del alumno.
     *
     * @param correctionId la entrada de la cola
     * @param evaluationId la evaluacion, para bloquearla
     * @param contentId    el cuestionario, que agrupa el aviso
     * @param challengeId  el desafio del motor
     * @param authorId     el profesor, destinatario del aviso
     * @param organizationId HU112: the organization of the content, carried into the notice event
     */
    record HandoffRow(UUID correctionId, UUID evaluationId, UUID contentId, UUID challengeId, String authorId,
                      UUID organizationId) {
    }

    /**
     * HU96-CA1 - Las respuestas que entraron en la ventana del preaviso y todavia no lo recibieron: desde
     * {@code pre_notice_at} y antes de {@code teacher_due_at}. Pasado el plazo del profesor ya no hay preaviso.
     *
     * @param organizationId organizacion del contenido
     * @param now  el instante del barrido
     * @param page el tamano del lote
     * @return las respuestas, las que entraron antes primero
     */
    @Query(HANDOFF_ROW + HANDOFF_FROM
            + "and e.preNoticeAt <= :now and e.teacherDueAt > :now and mc.preNoticeSentAt is null "
            + "order by e.preNoticeAt asc, mc.id asc")
    List<HandoffRow> findPreNoticeCandidates(@Param("organizationId") UUID organizationId,
                                             @Param(NOW) Instant now, Pageable page);

    /**
     * HU96-CA2 - Las respuestas cuyo plazo del profesor ya vencio y falta marcar el traspaso o, con los avisos
     * encendidos, avisarlo mientras el profesor todavia puede cambiar la nota ({@code finalize_at}).
     *
     * @param organizationId organizacion del contenido
     * @param now    el instante del barrido
     * @param notify si los avisos estan encendidos
     * @param page   el tamano del lote
     * @return las respuestas, las que vencieron antes primero
     */
    @Query(HANDOFF_ROW + HANDOFF_FROM
            + "and e.teacherDueAt <= :now and (mc.handedToAiAt is null "
            + "or (:notify = true and mc.handoffNoticeSentAt is null and e.finalizeAt > :now)) "
            + "order by e.teacherDueAt asc, mc.id asc")
    List<HandoffRow> findHandoffCandidates(@Param("organizationId") UUID organizationId,
                                           @Param(NOW) Instant now, @Param("notify") boolean notify, Pageable page);

    /**
     * HU96 - Las preguntas pendientes de una evaluacion que siguen vigentes, con los mismos filtros de baja
     * logica que la cola: su entrada, la pregunta del contenido y el contenido. El finalizador solo asienta
     * si todas las pendientes estan aca.
     *
     * @param evaluationId la evaluacion
     * @return los ids de {@code evaluation_item}
     */
    @Query("select ei.id from ManualCorrectionEntity mc, EvaluationItemEntity ei, ContentItemEntity ci "
            + "where ei.id = mc.evaluationItemId and ci.id = ei.contentItemId "
            + "and ei.evaluationId = :evaluationId and ei.status = '" + EvaluationStatus.PENDING + "' "
            + "and mc.deletedAt is null and ei.deletedAt is null "
            + "and ci.deletedAt is null and ci.content.deletedAt is null")
    List<Long> findActivePendingItemIds(@Param("evaluationId") UUID evaluationId);

    /**
     * HU96 - Las entradas de la cola de estas preguntas de una evaluacion.
     *
     * @param evaluationItemIds las filas de {@code evaluation_item}
     * @return las entradas vigentes
     */
    List<ManualCorrectionEntity> findByEvaluationItemIdInAndDeletedAtIsNull(Collection<Long> evaluationItemIds);

    /**
     * D22 - Una correccion manual con la version de la pregunta a la que corresponde.
     *
     * @param id            la correccion en la cola
     * @param itemVersionId la version de la pregunta dentro del intento
     */
    record CorrectionRef(UUID id, Long itemVersionId) {
    }

    /**
     * D22 - Las correcciones manuales de los intentos de una evaluacion, cada una con la version de su pregunta.
     * Las preguntas automaticas no tienen fila en la cola, asi que no aparecen.
     *
     * @param evaluationId la evaluacion del intento
     * @return una fila por pregunta corregida a mano; vacia si no hay ninguna
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$CorrectionRef("
            + "mc.id, ci.itemVersion.id) "
            + "from ManualCorrectionEntity mc, EvaluationItemEntity ei, ContentItemEntity ci "
            + "where ei.id = mc.evaluationItemId and ci.id = ei.contentItemId and ei.evaluationId = :evaluationId "
            + "and mc.deletedAt is null and ei.deletedAt is null and ci.deletedAt is null")
    List<CorrectionRef> findCorrectionRefsOf(@Param("evaluationId") UUID evaluationId);

    /**
     * HU91 - Las entradas de la cola con su sugerencia, para sumarla a lo que lista la cola.
     *
     * @param ids las respuestas de la cola
     * @return las entradas, en cualquier orden
     */
    List<ManualCorrectionEntity> findByIdIn(Collection<UUID> ids);
    /**
     * CI-75: proyeccion interna para el listado anonimo; el snapshot nunca se serializa al HTTP.
     * @param correction identificador y sugerencia persistidos
     * @param contentId contenido propio
     * @param questionId identificador de la pregunta del contenido, compartido entre entregas
     * @param questionNumber posicion de la pregunta desde 1
     * @param version version vista por el alumno
     * @param points maximo vigente
     * @param currentScore puntaje asentado
     * @param gradeScale escala de presentacion
     * @param answersSnapshot respuestas congeladas
     * @param teacherScoreFixed marca de la decision docente por respuesta
     */
    record SettledRow(ManualCorrectionEntity correction, UUID contentId, Long questionId, Integer questionNumber,
                      ItemVersionEntity version,
                      BigDecimal points, BigDecimal currentScore, Integer gradeScale, String answersSnapshot,
                      boolean teacherScoreFixed) {
    }

    /**
     * CI-75 / HU56: notas asentadas de un contenido propio, sin ordenar por tiempos ni agrupar entregas.
     * Filtra la baja logica de todas las tablas cruzadas, incluida la version vista y su item.
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId profesor del gateway
     * @param contentId contenido solicitado; uno ajeno o inexistente produce la misma lista vacia
     * @param types tipos de respuesta incluidos por el contrato
     * @return respuestas con nota, ordenadas por UUID aleatorio
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$SettledRow("
            + "mc, c.id, ci.id, ci.order, v, ei.pointsAssigned, ei.pointsObtained, c.gradeScale, e.answersSnapshot, ei.teacherScoreFixed) "
            + SETTLED_JOINS
            + "and e.contentId = c.id and c.id = :contentId and c.authorId = :teacherId "
            + "and c.organizationId = :organizationId "
            + SETTLED_FILTER + ACTIVE_CORRECTIONS
            + "and ci.deletedAt is null and c.deletedAt is null and v.deletedAt is null and item.deletedAt is null "
            + "order by mc.id asc")
    List<SettledRow> findSettledOf(@Param(ORGANIZATION_ID) UUID organizationId,
                                   @Param(TEACHER_ID) String teacherId, @Param(CONTENT_ID) UUID contentId,
                                   @Param(TYPES) Collection<ItemType> types);

    /**
     * CI-75: proyeccion interna de respuestas asentadas para rectificacion masiva.
     * @param correctionId identificador anonimo persistido de la respuesta
     * @param evaluationId evaluacion para bloqueo y consolidacion
     * @param contentItemId pregunta del contenido dentro de la evaluacion
     * @param pointsAssigned puntaje maximo vigente de la pregunta
     * @param pointsObtained puntaje ya asentado
     */
    record BulkTarget(UUID correctionId, UUID evaluationId, Long contentItemId,
                      BigDecimal pointsAssigned, BigDecimal pointsObtained) {
    }

    /**
     * CI-75 / HU56: busca las respuestas con nota asentada pertenecientes a un contenido propio del profesor
     * y a la pregunta solicitada.
     * Filtra la baja logica de todas las tablas cruzadas y acota el alcance al contenido y pregunta solicitados.
     * @param organizationId organization that owns the requested content
     * @param ids identificadores de correccion solicitados
     * @param contentId contenido acotado obligatorio
     * @param questionId identificador de la pregunta del cuestionario (content_items.id)
     * @param teacherId profesor autenticado
     * @param types tipos de respuesta rectificables (OPEN_ANSWER y SHORT_ANSWER)
     * @return respuestas activas pertenecientes al contenido, pregunta y profesor solicitados
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$BulkTarget("
            + "mc.id, ei.evaluationId, ci.id, ei.pointsAssigned, ei.pointsObtained) "
            + SETTLED_JOINS
            + "and mc.id in :ids "
            + "and e.contentId = c.id and c.id = :contentId and c.authorId = :teacherId "
            + "and ci.id = :questionId and c.organizationId = :organizationId "
            + SETTLED_FILTER + ACTIVE_CORRECTIONS
            + "and ci.deletedAt is null and c.deletedAt is null and v.deletedAt is null and item.deletedAt is null")
    List<BulkTarget> findBulkTargets(@Param(ORGANIZATION_ID) UUID organizationId,
                                     @Param(IDS) Collection<UUID> ids,
                                     @Param(CONTENT_ID) UUID contentId,
                                     @Param("questionId") Long questionId,
                                     @Param(TEACHER_ID) String teacherId,
                                     @Param(TYPES) Collection<ItemType> types);

    /**
     * Decision del usuario 2026-10-25 / CI-75: cortas con puntaje recien asentado, para darles UUID al cierre.
     * No cambia la cola pendiente ni se invoca durante una lectura.
     * Una entrada dada de baja conserva su UUID y no se recrea por la restriccion unica.
     * @param evaluationId evaluacion cerrada dentro de la misma transaccion
     * @param type tipo SHORT_ANSWER
     * @return detalles activos sin identificador de correccion previo
     */
    @Query("select ei.id from EvaluationItemEntity ei, EvaluationEntity e, "
            + "ContentItemEntity ci join ci.content c join ci.itemVersion v join v.item item "
            + "where ei.evaluationId = :evaluationId and e.id = ei.evaluationId and ci.id = ei.contentItemId "
            + "and e.contentId = c.id and v.type = :type and ei.pointsObtained is not null "
            + "and ei.deletedAt is null and e.deletedAt is null and ci.deletedAt is null and c.deletedAt is null "
            + "and v.deletedAt is null and item.deletedAt is null "
            + "and not exists (select mc.id from ManualCorrectionEntity mc where mc.evaluationItemId = ei.id)")
    List<Long> findUnregisteredSettledItems(@Param("evaluationId") UUID evaluationId, @Param("type") ItemType type);



    /**
     * Lista respuestas pendientes del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param now instante de corte
     * @return cola anonima
     */
    @Query(PENDING_ROW_SELECT
            + PENDING_IN_COURSE_FROM
            + QUEUE_ORDER)
    List<PendingRow> findPendingInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                          @Param(COHORT_ID) UUID cohortId, @Param(NOW) Instant now);

    /**
     * Lista pendientes y corregidas del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param now instante de corte
     * @return cola anonima
     */
    @Query(PENDING_ROW_SELECT
            + COURSE_QUEUE_WITH_GRADED_FROM
            + QUEUE_ORDER)
    List<PendingRow> findQueueWithGradedInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                          @Param(COHORT_ID) UUID cohortId, @Param(NOW) Instant now);

    /**
     * Cuenta respuestas pendientes por contenido del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param now instante de corte
     * @return conteos
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$PendingCount("
            + "ci.content.id, ci.content.challengeId, count(mc), min(e.correctionDueAt), min(e.teacherDueAt), "
            + "min(coalesce(e.finalizeAt, e.correctionDueAt))) "
            + PENDING_IN_COURSE_FROM
            + "group by ci.content.id, ci.content.challengeId order by min(mc.createdAt) asc, ci.content.id asc")
    List<PendingCount> countPendingInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                          @Param(COHORT_ID) UUID cohortId, @Param(NOW) Instant now);

    /**
     * Issue #169: las respuestas que esperan nota en una cohorte, ya agregadas por la base.
     *
     * @param total             cuantas respuestas abiertas esperan nota y no vencieron
     * @param dueSoon           de esas, cuantas tienen su corte ({@link #EFFECTIVE_DUE_AT}) dentro de la ventana
     * @param withDeadline      de esas, cuantas tienen corte
     * @param oldestSubmittedAt la entrega mas vieja que todavia espera nota, con la hora del motor (HU102,
     *                          {@code closed_at}) y {@code created_at} si falta; {@code null} si no hay pendientes
     */
    record PendingSummary(long total, long dueSoon, long withDeadline, Instant oldestSubmittedAt) {
    }

    /**
     * Issue #169: resume las pendientes de la cohorte en una sola fila, con los mismos cruces, bajas logicas y
     * corte de vencimiento que la cola del curso ({@link #PENDING_IN_COURSE_FROM}), para que el total coincida
     * con lo que ve el profesor. Nada se trae al servicio: los conteos los hace PostgreSQL.
     *
     * @param organizationId HU112: la organizacion de quien consulta; nunca se suma entre organizaciones
     * @param cohortId       la cohorte
     * @param now            el instante de la consulta: lo vencido no se cuenta (HU82)
     * @param dueSoonLimit   el fin de la ventana de {@code due_soon}
     * @return una fila con los conteos; con todo en cero y la fecha en null si no hay pendientes
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$PendingSummary("
            + "count(mc), count(case when " + EFFECTIVE_DUE_AT + " <= :dueSoonLimit then 1 end), "
            + "count(" + EFFECTIVE_DUE_AT + "), min(coalesce(e.closedAt, e.createdAt))) "
            + PENDING_IN_COURSE_FROM)
    PendingSummary summarizePendingInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                            @Param(COHORT_ID) UUID cohortId, @Param(NOW) Instant now,
                                            @Param("dueSoonLimit") Instant dueSoonLimit);


    /**
     * Lista respuestas asentadas de una version del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param cohortId curso
     * @param contentId version
     * @param types tipos corregibles
     * @return respuestas anonimas
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$SettledRow("
            + "mc, c.id, ci.id, ci.order, v, ei.pointsAssigned, ei.pointsObtained, c.gradeScale, e.answersSnapshot, ei.teacherScoreFixed) "
            + SETTLED_JOINS
            + "and e.contentId = c.id and c.id = :contentId and c.courseCohortId = :cohortId "
            + "and c.organizationId = :organizationId "
            + SETTLED_FILTER + ACTIVE_CORRECTIONS
            + "and ci.deletedAt is null and c.deletedAt is null and v.deletedAt is null and item.deletedAt is null "
            + "order by mc.id asc")
    List<SettledRow> findSettledOfInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                           @Param(COHORT_ID) UUID cohortId, @Param(CONTENT_ID) UUID contentId,
                                 @Param(TYPES) Collection<ItemType> types);

    /**
     * Busca destinos de rectificacion masiva del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param ids correcciones
     * @param contentId version
     * @param questionId pregunta
     * @param cohortId curso
     * @param types tipos corregibles
     * @return destinos validos
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$BulkTarget("
            + "mc.id, ei.evaluationId, ci.id, ei.pointsAssigned, ei.pointsObtained) "
            + SETTLED_JOINS
            + "and mc.id in :ids "
            + "and e.contentId = c.id and c.id = :contentId and c.courseCohortId = :cohortId "
            + "and ci.id = :questionId and c.organizationId = :organizationId "
            + SETTLED_FILTER + ACTIVE_CORRECTIONS
            + "and ci.deletedAt is null and c.deletedAt is null and v.deletedAt is null and item.deletedAt is null")
    List<BulkTarget> findBulkTargetsInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                     @Param(IDS) Collection<UUID> ids,
                                     @Param(CONTENT_ID) UUID contentId,
                                     @Param("questionId") Long questionId,
                                     @Param(COHORT_ID) UUID cohortId,
                                     @Param(TYPES) Collection<ItemType> types);

    /**
     * Version del cuestionario de un desafio que ya tiene intentos en el curso.
     * @param contentId version
     * @param versionNumber numero de version, contando las anteriores dadas de baja, como el historial
     * @param attempts entregas vivas de esa version
     */
    record AttemptedVersion(UUID contentId, long versionNumber, long attempts) {
    }

    /**
     * Las versiones del cuestionario de un desafio en un curso que tienen intentos: las unicas con algo
     * para rectificar. Se filtra por curso, no por autor, para que lea cualquier docente del curso.
     * @param organizationId HU112: organizacion de quien consulta
     * @param challengeId desafio del motor
     * @param cohortId curso
     * @return versiones con intentos, de la mas nueva a la mas vieja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository$AttemptedVersion(c.id, "
            + "(select count(older) from ContentEntity older "
            + "where older.challengeId = c.challengeId and older.createdAt <= c.createdAt), count(e.id)) "
            + "from ContentEntity c, EvaluationEntity e "
            + "where e.contentId = c.id and c.challengeId = :challengeId and c.courseCohortId = :cohortId "
            + "and c.organizationId = :organizationId and c.deletedAt is null and e.deletedAt is null "
            + "group by c.id, c.challengeId, c.createdAt order by c.createdAt desc")
    List<AttemptedVersion> findAttemptedVersionsInCourse(@Param(ORGANIZATION_ID) UUID organizationId,
                                                         @Param("challengeId") UUID challengeId,
                                                         @Param(COHORT_ID) UUID cohortId);
}
