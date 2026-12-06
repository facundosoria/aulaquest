package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.models.XpSourceType;
import com.utn.tpi.roadmap.rules.RuleGap;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Datos que intercambiamos con el motor de desafíos (§3.0).
 * Modelo interno: el mecanismo y los payloads son el pendiente #9.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ProgressDtos {

    /**
     * Resultado del motor (compatible con v1, v2 y el evento de cierre v3 del Grupo 9).
     * El XP llega calculado en el evento y se suma tal cual (RF-CFG-06):
     * Roadmap no lo recalcula. Conserva subtractLive para el histórico
     * "nunca perdió una vida" (agent.md §3.1b, RF-RNK-05/11/12).
     * @param courseCohortId cohorte (Courses; en JSON es {@code course_id})
     * @param studentId estudiante
     * @param challengeId desafío del motor
     * @param xp XP nuevo del intento completado, a sumar al total
     * @param subtractLive indica si el intento consume una vida (D-HU3-01)
     * @param passed si superó el desafío (veredicto PASSED o status APPROVED)
     * @param nodeIdHint {@code nodeId} del evento de cierre v3, si vino; {@code null} en v1/v2 o
     *                   en intentos abiertos antes de ese contrato. Resolución primaria del nodo
     *                   solo si el nodo existe y su {@code challengeId} coincide con el del
     *                   evento; si no coincide o no existe, cae al fallback por {@code challengeId}
     *                   (D-EVCIERRE-02)
     * @param score nota en la escala de Motor; null si no hubo corrección
     * @param attemptNumber número de intento del Motor; {@code null} en v1/v2 y en
     *                      {@code LIVES}/{@code LLM}, que no se numeran (T-30.4)
     * @param attemptId id del intento cerrado; {@code null} en v1/v2
     * @param status estado del intento cerrado; {@code null} en v1/v2
     * @param requiredMinimumsMet mínimos comprobados por el origen, nullable
     * @param maxScore escala informada por Motor, nullable
     * @param ideTutorial true si el cierre es del desafio tutorial del IDE (marca del Motor)
     */
    record ChallengeResult(UUID courseCohortId, UUID studentId, UUID challengeId,
                           long xp, boolean subtractLive, boolean passed, UUID nodeIdHint,
                           Integer score, Integer attemptNumber, UUID attemptId, String status,
                           Boolean requiredMinimumsMet, Integer maxScore, boolean ideTutorial) {

        /** Constructor compatible con los cierres anteriores al indicador.
         * @param cohortId cohorte
         * @param userId alumno
         * @param chId desafío
         * @param earnedXp XP recibido
         * @param isSubtractLive consumo de vida
         * @param isPassed veredicto
         * @param hintNodeId nodo
         * @param gotScore nota
         * @param attemptNo número de intento
         * @param idAttempt identidad del intento
         * @param resultStatus estado institucional
         */
        public ChallengeResult(UUID cohortId, UUID userId, UUID chId, long earnedXp, boolean isSubtractLive,
                               boolean isPassed, UUID hintNodeId, Integer gotScore, Integer attemptNo,
                               UUID idAttempt, String resultStatus) {
            this(cohortId, userId, chId, earnedXp, isSubtractLive, isPassed, hintNodeId, gotScore, attemptNo,
                    idAttempt, resultStatus, null, null, false);
        }

        /**
         * Constructor de conveniencia sin identidad ni estado del intento (v1/v2 y tests).
         * @param cohortId cohorte
         * @param userId estudiante
         * @param chId desafío
         * @param earnedXp XP del intento
         * @param isSubtractLive si consume una vida
         * @param isPassed si aprobó
         * @param hintNodeId nodo informado por el evento, o {@code null}
         * @param gotScore nota 0 a 100, o {@code null}
         * @param attemptNo número de intento, o {@code null}
         */
        public ChallengeResult(UUID cohortId, UUID userId, UUID chId, long earnedXp, boolean isSubtractLive,
                               boolean isPassed, UUID hintNodeId, Integer gotScore, Integer attemptNo) {
            this(cohortId, userId, chId, earnedXp, isSubtractLive, isPassed, hintNodeId, gotScore, attemptNo,
                    null, null);
        }

        /**
         * Constructor de conveniencia sin {@code nodeIdHint} (v1/v2, sin ese dato).
         * @param cohortId cohorte (Courses; en JSON es {@code course_id})
         * @param userId estudiante
         * @param chId desafío del motor
         * @param earnedXp XP nuevo del intento completado
         * @param isSubtractLive indica si el intento consume una vida
         * @param isPassed si superó el desafío
         */
        public ChallengeResult(UUID cohortId, UUID userId, UUID chId, long earnedXp, boolean isSubtractLive,
                               boolean isPassed) {
            this(cohortId, userId, chId, earnedXp, isSubtractLive, isPassed, null, null, null, null, null);
        }

        /**
         * Constructor de conveniencia cuando subtractLive no viene explícito.
         * En v2, si no aprobó consume vida; si aprobó, no consume.
         * @param cohortId cohorte (Courses; en JSON es {@code course_id})
         * @param userId estudiante
         * @param chId desafío del motor
         * @param earnedXp XP nuevo del intento completado
         * @param isPassed si superó el desafío
         */
        public ChallengeResult(UUID cohortId, UUID userId, UUID chId, long earnedXp, boolean isPassed) {
            this(cohortId, userId, chId, earnedXp, !isPassed, isPassed);
        }
    }

    /**
     * HU-06: nodo de contenido marcado como leído.
     * @param studentId estudiante autenticado
     * @param nodeId nodo de contenido
     * @param readAt cuándo se marcó por primera vez (CA2: no cambia si se repite)
     * @param awardedBadgeIds insignias otorgadas por esta lectura; vacío si ya estaba leído
     */
    record ContentRead(@JsonProperty("student_id") UUID studentId, @JsonProperty("node_id") UUID nodeId,
                       @JsonProperty("read_at") Instant readAt,
                       @JsonProperty("awarded_badge_ids") List<UUID> awardedBadgeIds) {
    }

    /**
     * Estado de un nodo para el progreso general del alumno.
     * @param nodeId nodo
     * @param status bloqueado, habilitado o completado
     * @param blockReason motivo del bloqueo; {@code null} si el nodo está habilitado o completado
     * @param completionCountable si integra el avance visible del alumno
     * @param missing lo que falta de la regla del nodo (T-59.5); solo viaja con {@code prerequisite_pending}
     * @param unitMissing lo que falta de la regla de su unidad; solo viaja con
     *                    {@code unit_prerequisite_pending}
     */
    record NodeProgressView(
            @JsonProperty("node_id") UUID nodeId,
            NodeStatus status,
            @JsonProperty("block_reason")
            @Schema(description = "Motivo del bloqueo, calculado por el mismo evaluador que el gate; "
                    + "null si el nodo está habilitado o completado", nullable = true,
                    allowableValues = {"not_enrolled", "course_archived",
                            "content_not_read", "prerequisite_pending", "unit_prerequisite_pending", "no_lives",
                            "group_restricted", "date_restricted",
                            "lives_available", "origin_unavailable", "challenge_unavailable",
                            "challenge_not_published", "node_unavailable"},
                    example = "prerequisite_pending") NodeBlockReason blockReason,
            @JsonProperty("completion_countable")
            @Schema(description = "Indica si el nodo integra el avance visible del alumno. START/END no cuentan; "
                    + "una recuperación cuenta solo mientras la inscripción tiene una recuperación pendiente "
                    + "(el mismo criterio que total_nodes del resumen de salud).")
            boolean completionCountable,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(description = "Lo que le falta al alumno de la regla del nodo, calculado por el mismo "
                    + "evaluador que el gate. Solo viaja con block_reason prerequisite_pending")
            MissingRule missing,
            @JsonProperty("unit_missing")
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(description = "Lo que le falta al alumno de la regla de la unidad del nodo. Solo viaja con "
                    + "block_reason unit_prerequisite_pending") MissingRule unitMissing) {

        /**
         * Vista sin faltante, para un nodo habilitado, completado o bloqueado por otro motivo.
         * @param id nodo
         * @param state bloqueado, habilitado o completado
         * @param reason motivo del bloqueo; {@code null} si no está bloqueado
         */
        public NodeProgressView(UUID id, NodeStatus state, NodeBlockReason reason) {
            this(id, state, reason, true, null, null);
        }
    }

    /**
     * Lo que le falta al alumno de una regla combinada (T-59.5): el {@code RuleGap} del evaluador. Solo
     * trae lo que no se cumple, con los elementos por id (el front los resuelve con el roadmap que ya tiene).
     * @param op cómo se combinan los elementos que faltan: {@code AND} (todos) u {@code OR} (alguno)
     * @param missingXp XP que le faltan para el mínimo del grupo; 0 si no hay mínimo o ya lo tiene
     * @param missingElements nodos o unidades del grupo que todavía no superó
     * @param missingGroups grupos hijos que no se cumplen
     * @param missingSubsections cuáles de los elementos del grupo son subsecciones y de qué unidad
     *                           (T-58.2); no viaja si ninguno lo es
     */
    record MissingRule(
            @Schema(description = "Cómo se combinan los elementos del grupo", example = "AND") PrerequisiteMode op,
            @JsonProperty("missing_xp") @Schema(description = "XP que le faltan para el mínimo del grupo",
                    example = "0") long missingXp,
            @JsonProperty("missing_elements") List<UUID> missingElements,
            @JsonProperty("missing_groups") List<MissingRule> missingGroups,
            @JsonProperty("missing_subsections")
            @JsonInclude(JsonInclude.Include.NON_EMPTY)
            @Schema(description = "Elementos del grupo que son subsecciones, con su unidad. Solo viaja en "
                    + "unit_missing y si alguno lo es") List<MissingSubsection> missingSubsections) {

        /**
         * Faltante sin subsecciones, como antes de T-58.2.
         * @param groupOp cómo se combinan los elementos que faltan
         * @param xp XP que le faltan para el mínimo del grupo
         * @param elements nodos o unidades que todavía no superó
         * @param groups grupos hijos que no se cumplen
         */
        public MissingRule(PrerequisiteMode groupOp, long xp, List<UUID> elements, List<MissingRule> groups) {
            this(groupOp, xp, elements, groups, List.of());
        }

        /**
         * Pasa el faltante del dominio al contrato HTTP.
         * @param gap faltante de la regla; nulo si no hay
         * @return el DTO equivalente, o {@code null} si no hay faltante
         */
        public static MissingRule from(RuleGap gap) {
            return from(gap, elementId -> Optional.empty());
        }

        /**
         * Pasa el faltante al contrato y nombra las subsecciones (T-58.2).
         * @param gap faltante de la regla; nulo si no hay
         * @param parentOf unidad de cada elemento que es subsección; vacío si no lo es
         * @return el DTO equivalente, o {@code null} si no hay faltante
         */
        public static MissingRule from(RuleGap gap, Function<UUID, Optional<UUID>> parentOf) {
            if (gap == null) {
                return null;
            }
            List<MissingSubsection> subsections = gap.missingElements().stream()
                    .flatMap(elementId -> parentOf.apply(elementId).stream()
                            .map(parentId -> new MissingSubsection(elementId, parentId)))
                    .toList();
            return new MissingRule(gap.op(), gap.missingXp(), gap.missingElements(),
                    gap.missingGroups().stream().map(group -> from(group, parentOf)).toList(), subsections);
        }
    }

    /**
     * Subsección que le falta al alumno, con la unidad que la contiene (T-58.2).
     * @param sectionId subsección exigida, también en {@code missing_elements}
     * @param parentSectionId unidad que la contiene
     */
    record MissingSubsection(@JsonProperty("section_id") UUID sectionId,
                             @JsonProperty(WireNames.PARENT_SECTION_ID) UUID parentSectionId) {
    }

    /**
     * Progreso general del alumno en el curso: XP, vidas vigentes (Inventario,
     * HT-03) y el estado de cada nodo del roadmap.
     * @param studentId alumno
     * @param courseCohortId cohorte (Courses; en JSON es {@code course_id})
     * @param roadmapId roadmap del avance (T-17.2): un curso puede tener varios
     * @param xpTotal XP acumulado en el curso
     * @param currentLives vidas vigentes (saldo del ledger de Accounting)
     * @param reservedLives vidas retenidas por intentos abiertos: no se pueden
     *                      poner en juego, pero siguen siendo del alumno
     * @param freeLives vidas que puede poner en juego ahora
     *                  ({@code current_lives - reserved_lives}): es el número que
     *                  decide el Gate, no el saldo
     * @param recoveryPending proyección informativa de "sin vidas libres"
     *                        ({@code recovery_pending}); NO decide el Gate ni la
     *                        elegibilidad, que siguen leyendo Accounting; usa el
     *                        mismo criterio que habilita la recuperación (#236)
     * @param currentStreak racha vigente de días con actividad (HU-73)
     * @param maxStreak racha máxima calculada desde el historial de actividad
     *                  (HU-73); {@code student_course.max_streak} actúa como caché
     *                  opcional para futuros consumidores (p. ej. insignias)
     * @param nodes estado de cada nodo del roadmap
     */
    record StudentProgress(@JsonProperty("student_id") UUID studentId,
                           @JsonProperty("course_id") UUID courseCohortId,
                           @JsonProperty("roadmap_id") UUID roadmapId,
                           @JsonProperty("xp_total") long xpTotal,
                           @JsonProperty("current_lives") int currentLives,
                           @JsonProperty("reserved_lives") int reservedLives,
                           @JsonProperty("free_lives") int freeLives,
                           @JsonProperty("recovery_pending") boolean recoveryPending,
                           @JsonProperty("current_streak") int currentStreak,
                           @JsonProperty("max_streak") int maxStreak, List<NodeProgressView> nodes) {
    }

    /**
     * Contrato Backoffice ↔ Roadmap (#134): página de progreso de toda la
     * cohorte para consumidores de servicio (arranque en frío). Reutiliza
     * {@link StudentProgress} por alumno.
     * @param content progreso por alumno de la página
     * @param page índice de página (0-based)
     * @param size tamaño de página
     * @param totalElements total de alumnos activos de la cohorte
     * @param totalPages total de páginas
     */
    record CohortProgressPage(List<StudentProgress> content, int page, int size,
                              @JsonProperty("total_elements") long totalElements,
                              @JsonProperty("total_pages") int totalPages) {
    }

    /**
     * HU-19 (T-19.1): avance de lectura obligatoria de una sección para el alumno,
     * cuántos nodos de contenido obligatorios tiene y cuántos ya leyó.
     * @param roadmapId roadmap de la sección (T-17.2)
     * @param sectionId sección consultada
     * @param mandatoryTotal nodos de contenido obligatorios que tiene la sección
     * @param readCount cuántos de esos ya leyó el alumno
     * @param complete si ya leyó todo lo obligatorio (una sección sin obligatorios
     *                 está completa por vacuidad, CA3)
     */
    record SectionReadingProgressView(@JsonProperty("roadmap_id") UUID roadmapId,
                                      @JsonProperty("section_id") UUID sectionId,
                                      @JsonProperty("mandatory_total") int mandatoryTotal,
                                      @JsonProperty("read_count") int readCount, boolean complete) {

        /**
         * Arma la vista a partir del agregado que calcula el servicio.
         * @param roadmapId roadmap de la sección
         * @param sectionId sección consultada
         * @param progress agregado calculado
         * @return la vista
         */
        public static SectionReadingProgressView from(UUID roadmapId, UUID sectionId,
                                                      SectionReadingProgress progress) {
            return new SectionReadingProgressView(roadmapId, sectionId, progress.getMandatoryTotal(),
                    progress.getReadCount(), progress.isComplete());
        }
    }

    /**
     * Fila del historial de XP paginado del alumno (issue #349).
     * @param idAttempt intento del Motor (null en legacy)
     * @param challengeId desafío que generó el movimiento
     * @param nodeId nodo resuelto en el cierre
     * @param sectionId sección donde se ganó
     * @param roadmapId roadmap donde se ganó; null en datos sin roadmap
     * @param xp XP recibido (con signo: una rectificación puede ser negativa)
     * @param bonusXp parte del XP que es bono de meta diaria (#518); desglose, nunca un monto aparte. Con signo,
     *               igual que el XP: la reversión y la rectificación lo compensan
     * @param countedInCourse si sumó a total_xp del curso o fue propio de un roadmap ROADMAP
     * @param resultRevision revisión del resultado del intento
     * @param previousResultRevision revisión previa declarada por Motor
     * @param postPassRepeat si fue repetición de un nodo ya aprobado
     * @param status estado del intento al cerrarse
     * @param attemptNumber número de intento reportado por el Motor
     * @param score nota de Motor
     * @param maxScore escala explícita de la nota
     * @param requiredMinimumsMet mínimos conocidos para esta revisión
     * @param sourceType origen del XP (#476): CHALLENGE o MARKET_CHEST, para que el front muestre «Cofre»
     * @param referenceId id externo del origen; el {@code order_id} de Mercado en un cofre
     * @param recordedAt cuándo se registró
     */
    record XpMovementView(@JsonProperty("id_attempt") UUID idAttempt,
                          @JsonProperty("challenge_id") UUID challengeId,
                          @JsonProperty("node_id") UUID nodeId,
                          @JsonProperty("section_id") UUID sectionId,
                          @JsonProperty("roadmap_id") UUID roadmapId,
                          @JsonProperty("xp") long xp,
                          @JsonProperty("bonus_xp") long bonusXp,
                          @JsonProperty("counted_in_course") boolean countedInCourse,
                          @JsonProperty("result_revision") Integer resultRevision,
                          @JsonProperty("previous_result_revision") Integer previousResultRevision,
                          @JsonProperty("post_pass_repeat") boolean postPassRepeat,
                          @JsonProperty("status") String status,
                          @JsonProperty("attempt_number") Integer attemptNumber,
                          @JsonProperty("score") Integer score,
                          @JsonProperty("max_score") Integer maxScore,
                          @JsonProperty("required_minimums_met") Boolean requiredMinimumsMet,
                          @JsonProperty("source_type") XpSourceType sourceType,
                          @JsonProperty("reference_id") String referenceId,
                          @JsonProperty("recorded_at") Instant recordedAt) {

        /**
         * Arma la vista desde la entidad.
         * @param entity movimiento persistido
         * @return la vista
         */
        public static XpMovementView from(XpMovementEntity entity) {
            return new XpMovementView(entity.getAttemptId(), entity.getChallengeId(), entity.getNodeId(),
                    entity.getSectionId(), entity.getRoadmapId(), entity.getXp(), entity.getBonusXp(),
                    entity.isCountedInCourse(),
                    entity.getResultRevision(), entity.getPreviousResultRevision(), entity.isPostPassRepeat(),
                    entity.getStatus(), entity.getAttemptNumber(), entity.getScore(), entity.getMaxScore(),
                    entity.getRequiredMinimumsMet(), entity.getSourceType(), entity.getReferenceId(),
                    entity.getRecordedAt());
        }
    }
}
