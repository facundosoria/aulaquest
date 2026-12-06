package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.annotation.JsonValue;
import com.utn.tpi.roadmap.dtos.StudentDashboardDtos.CourseComparison;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.models.RankingZone;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTOs del ranking de la cohorte (HU-24, T-24.1). La respuesta cambia según
 * el rol: el servidor arma la vista y nunca envía lo que ese rol no puede
 * ver (RF-RNK-03), así el front no recorta nada.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RankingDtos {

    /**
     * Vista del ranking; su forma depende del rol que consulta.
     */
    @Schema(description = "Ranking de la cohorte; la forma depende del rol",
            oneOf = {StudentRankingView.class, StaffRankingView.class})
    sealed interface RankingView permits StudentRankingView, StaffRankingView, DisclosedStudentRankingView {
    }

    /** Respuesta estudiantil con datos de compañeros redactados en el servidor.
     * @param json respuesta filtrada
     */
    record DisclosedStudentRankingView(Map<String, Object> json) implements RankingView {
        /** @return respuesta filtrada */
        @JsonValue public Map<String, Object> value() {
            return json;
        }
    }

    /**
     * @param studentId alumno; ausente en una fila anónima
     * @param pseudonym seudónimo por puesto; en una identificada, solo sin perfil
     * @param xpTotal XP acumulado en el curso
     * @param standing puesto, percentil y zona; viajan al nivel de la fila
     * @param displayPosition número consecutivo de la fila en el orden oficial
     * @param stats nivel, datos de desempate y criterio que resolvió el empate
     * @param profile perfil de Users; solo para el profesor y si respondió
     * @param cut corte que abre esta fila, solo en la vista paginada del profesor
     * @param gapBefore salto de puestos con la fila previa, solo en la vista paginada
     * @param celebrationDance baile equipado, solo en el podio
     * @param celebrationAvatar apariencia del personaje, solo en el podio; sin identidad
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "RankingRow", description = "Fila del ranking: identificada lleva student_id; "
            + "anónima lleva solo pseudonym. position, percentile y zone van al nivel de la fila")
    record RankingRow(
            @Schema(description = "Alumno; solo en filas identificadas", nullable = true)
            @JsonProperty("student_id") UUID studentId,
            @Schema(description = "Nombre de respaldo por puesto si no se pudo cargar el perfil desde Users",
                    nullable = true,
                    example = "Estudiante #07") String pseudonym,
            @Schema(example = "1250") @JsonProperty("xp_total") long xpTotal,
            @JsonUnwrapped Standing standing,
            RowStats stats,
            @Schema(nullable = true) RowProfile profile,
            @Schema(nullable = true, allowableValues = {"p90", "p10"}, description = "Solo en la vista "
                    + "paginada del profesor con sort=pos,asc y sin q ni zone: p90 si esta es la primera "
                    + "fila pasado el corte P90 (la fila previa es P90 y esta no); p10 si es la primera "
                    + "del decil inferior. La fila previa puede estar en la página anterior. Con otro "
                    + "orden o filtro se omite") RankingZone cut,
            @Schema(nullable = true, description = "Solo en la vista paginada del profesor con "
                    + "sort=pos,asc y sin q ni zone: true si el puesto salta más de uno respecto de la "
                    + "fila previa (la primera: false). Con otro orden o filtro se omite")
            @JsonProperty("gap_before") Boolean gapBefore,
            @Schema(nullable = true, description = "Solo en los tres primeros puestos (con empates): "
                    + "id del baile equipado en el avatar global", example = "samba")
            @JsonProperty("celebration_dance") String celebrationDance,
            @Schema(nullable = true, description = "Solo en los tres primeros puestos (con empates): "
                    + "apariencia del personaje (clase, cabeza, pelo, ropa y colores), tomada de una lista "
                    + "permitida del avatar global; nunca su JSON completo ni datos de identidad")
            @JsonProperty("celebration_avatar") Map<String, Object> celebrationAvatar,
            @Schema(description = "Número de fila en el orden oficial antes de filtrar o paginar. "
                    + "El puesto compartido, percentil y zona se informan por separado.", example = "17")
            @JsonProperty("display_position") Integer displayPosition) {

        /**
         * Fila con perfil y sin marcas de página.
         * @param student alumno de la fila
         * @param alias seudónimo; null si hay perfil
         * @param xp XP acumulado en el curso
         * @param place puesto, percentil y zona
         * @param rowStats nivel y datos de desempate
         * @param userProfile perfil de Users
         */
        public RankingRow(UUID student, String alias, long xp, Standing place, RowStats rowStats,
                          RowProfile userProfile) {
            this(student, alias, xp, place, rowStats, userProfile, null, null, null, null, null);
        }

        /**
         * Fila sin perfil: la anónima y la propia del alumno.
         * @param student alumno; null en una fila anónima
         * @param alias seudónimo por puesto; null en una fila identificada
         * @param xp XP acumulado en el curso
         * @param place puesto, percentil y zona
         * @param rowStats nivel y datos de desempate
         */
        public RankingRow(UUID student, String alias, long xp, Standing place, RowStats rowStats) {
            this(student, alias, xp, place, rowStats, null);
        }

        /**
         * Copia con el número consecutivo de la fila.
         * @param number posición en la lista oficial
         * @return la misma fila con su número
         */
        public RankingRow withDisplayPosition(int number) {
            return new RankingRow(studentId, pseudonym, xpTotal, standing, stats, profile, cut, gapBefore,
                    celebrationDance, celebrationAvatar, number);
        }

        /**
         * Copia con el perfil público o el seudónimo de respaldo.
         * @param alias seudónimo si falta el perfil
         * @param userProfile perfil de Users
         * @return la misma fila con su presentación
         */
        public RankingRow withProfile(String alias, RowProfile userProfile) {
            return new RankingRow(studentId, alias, xpTotal, standing, stats, userProfile, cut, gapBefore,
                    celebrationDance, celebrationAvatar, displayPosition);
        }

        /**
         * Copia con las marcas que la página calcula contra la fila previa.
         * @param newCut corte que abre la fila, o null
         * @param newGapBefore true si el puesto salta respecto de la fila previa
         * @return la misma fila con las marcas
         */
        public RankingRow withMarks(RankingZone newCut, boolean newGapBefore) {
            return new RankingRow(studentId, pseudonym, xpTotal, standing, stats, profile, newCut, newGapBefore,
                    celebrationDance, celebrationAvatar, displayPosition);
        }

        /**
         * Copia con lo que el podio muestra del alumno.
         * @param dance id del baile equipado, o null fuera del podio
         * @param look apariencia permitida, o null fuera del podio
         * @return la misma fila con la celebración
         */
        public RankingRow withCelebration(String dance, Map<String, Object> look) {
            return new RankingRow(studentId, pseudonym, xpTotal, standing, stats, profile, cut, gapBefore,
                    dance, look == null || look.isEmpty() ? null : look, displayPosition);
        }

        /**
         * Puesto de la fila.
         * @return puesto, desde 1
         */
        public int position() {
            return standing.position();
        }

        /**
         * Percentil de la fila.
         * @return percentil real del puesto (100 = primero)
         */
        public int percentile() {
            return standing.percentile();
        }

        /**
         * Zona de la fila.
         * @return zona del puesto
         */
        public RankingZone zone() {
            return standing.zone();
        }
    }

    /**
     * @param firstNames nombres
     * @param lastNames apellidos
     * @param fileNumber legajo; null si Users no lo informó
     * @param avatarUrl URL firmada del avatar, de vida corta; null si no tiene
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "RankingRowProfile", description = "Perfil del alumno en Users (HU-24, T-24.3)")
    record RowProfile(
            @Schema(example = "Camila") @JsonProperty("first_names") String firstNames,
            @Schema(example = "Sosa") @JsonProperty("last_names") String lastNames,
            @Schema(nullable = true, example = "404909") @JsonProperty("file_number") String fileNumber,
            @Schema(nullable = true) @JsonProperty("avatar_url") String avatarUrl) {
    }

    /**
     * @param levelProgressPct porcentaje dentro del nivel; null sin curva o al alcanzar el nivel máximo
     * @param level nivel según la curva PAR-09; null si Backoffice no responde
     * @param badges insignias ganadas, 1° criterio de desempate
     * @param lostLives vidas perdidas históricas; null mientras no haya fuente (P-28)
     * @param completedExercises ejercicios superados, 3° criterio de desempate
     * @param mandatoryPassedPct desafíos obligatorios superados, de 0 a 100
     * @param mandatoryPassed desafíos obligatorios disponibles que superó el alumno
     * @param mandatoryTotal desafíos obligatorios disponibles de la cohorte; 0 si no hay ninguno
     * @param tiebreak criterio que resolvió el empate de XP; null si no hubo empate
     * @param avgScore mejor nota promedio (T-45.11); null si no tiene notas
     * @param xpReachedAt último movimiento que sumó XP, al segundo; null si nunca sumó
     * @param rankingState estado académico calculado con las condiciones vigentes
     */
    @Schema(name = "RankingRowStats", description = "Nivel y datos de desempate de la fila (HU-25)")
    record RowStats(
            @Schema(nullable = true, example = "4") Integer level,
            @Schema(nullable = true, example = "20") @JsonProperty("level_progress_pct") Integer levelProgressPct,
            @Schema(example = "3") int badges,
            @Schema(nullable = true, description = "Dato del alumno según Accounting; null = no "
                    + "disponible, nunca 0. Es independiente del orden: tiebreak dice qué criterio ordenó")
            @JsonProperty("lost_lives") Integer lostLives,
            @Schema(example = "9") @JsonProperty("completed_exercises") int completedExercises,
            @Schema(example = "100") @JsonProperty("mandatory_passed_pct") int mandatoryPassedPct,
            @Schema(example = "8", description = "Mismo filtro que mandatory_total: los desafíos "
                    + "obligatorios disponibles que superó") @JsonProperty("mandatory_passed") int mandatoryPassed,
            @Schema(example = "10", description = "Desafíos obligatorios disponibles de la cohorte; "
                    + "mandatory_passed_pct sale de mandatory_passed sobre este total")
            @JsonProperty("mandatory_total") int mandatoryTotal,
            @Schema(nullable = true) RankingTiebreakCriterion tiebreak,
            @Schema(nullable = true, example = "85.5",
                    description = "Promedio de la mejor nota de cada desafío rendido; null si no tiene ninguna")
            @JsonProperty("avg_score") Double avgScore,
            @Schema(nullable = true, example = "2026-10-20T14:03:27Z",
                    description = "Último movimiento que sumó XP en el ámbito, al segundo; último criterio "
                            + "de desempate (gana quien llegó antes). null si nunca sumó XP")
            @JsonProperty("xp_reached_at") Instant xpReachedAt, @JsonProperty("ranking_state") String rankingState) {
    }

    /**
     * Ventana de una respuesta paginada; ausente en la respuesta sin paginar.
     * @param page página devuelta, desde 0
     * @param size tamaño de página pedido
     * @param totalElements filas del conjunto filtrado, no solo las de la página
     * @param totalPages páginas del conjunto filtrado; 0 si no quedó ninguna fila
     */
    @Schema(name = "RankingPageInfo", description = "Metadatos de página; solo con page, size, sort, q o zone")
    record PageInfo(
            @Schema(example = "0") int page,
            @Schema(example = "20") int size,
            @Schema(example = "137", description = "Filas del conjunto filtrado por q y zone (con ambos "
                    + "ausentes, la cohorte o comisión entera)") @JsonProperty("total_elements") int totalElements,
            @Schema(example = "7") @JsonProperty("total_pages") int totalPages) {
    }

    /**
     * Umbrales anónimos para los marcadores de zona. Se informa el puesto y el valor del criterio vigente.
     * @param p90 última fila habilitada en el decil superior; null si aún no hay candidatos
     * @param p10 primera fila en riesgo; null si no hay alumnos en riesgo
     */
    @Schema(name = "RankingStudentCutoffs", description = "Umbrales sin identidad para el criterio vigente.")
    record StudentCutoffs(StudentCutoff p90, StudentCutoff p10) {
    }

    /**
     * Umbral de una zona sin identidad ni estadísticas de la fila que lo determina.
     * @param position puesto del corte
     * @param zone zona del puesto de corte
     * @param xpTotal umbral de XP, presente solo si ese es el orden vigente
     * @param stats valor de nota, presente dentro de stats para conservar el contrato anterior
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record StudentCutoff(int position, RankingZone zone, @JsonProperty("xp_total") Long xpTotal, CutoffScore stats) {
    }

    /**
     * Valor de nota del umbral.
     * @param avgScore nota promedio, ausente si no aplica o no hay nota
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CutoffScore(@JsonProperty("avg_score") Double avgScore) {
    }

    /**
     * Puestos de corte que ve el profesor.
     * @param p90 último puesto habilitado en el decil superior; 0 si aún no hay candidatos
     * @param p10 primer puesto del decil inferior
     */
    @Schema(name = "RankingStaffCutoffs")
    record StaffCutoffs(@Schema(example = "2") int p90, @Schema(example = "23") int p10) {
    }

    /**
     * @param me fila propia
     * @param top3 primeros tres puestos en FULL o las filas cercanas en COMPACT
     * @param bottom3 lista vacía en las vistas configuradas
     * @param cutoffs filas de corte anónimas; null con menos de 10 inscriptos
     * @param list filas visibles con perfil público o nombre de respaldo
     * @param totalEnrolled inscriptos activos de la cohorte
     * @param dataStatus estado de frescura de los datos del ranking
     * @param generatedAt instante en el que se generó la vista
     * @param availableGroups comisiones del alumno para el selector (T-45.9)
     * @param rankingOrder criterio de orden del ranking (XP o SCORE, T-45.11)
     * @param roadmapId roadmap que guarda el ajuste de orden para hacerle PATCH
     * @param comparison anonymous XP comparison within this ranking's scope and group
     * @param paging ventana de {@code list} si se pidió paginar; null si no
     * @param visibility configuración aplicada a la vista del alumno
     * @param rules umbrales usados para calcular esta vista
     */
    @Schema(name = "StudentRankingView", description = "Ranking para el alumno. COMPACT muestra su fila y hasta dos "
            + "compañeros cercanos. FULL muestra el ranking completo con paginación opcional. Las filas visibles "
            + "incluyen el perfil público si Users lo entrega. Los cortes no identifican a ningún alumno.")
    record StudentRankingView(
            RankingRow me,
            List<RankingRow> top3,
            List<RankingRow> bottom3,
            @Schema(nullable = true) StudentCutoffs cutoffs,
            List<RankingRow> list,
            @JsonProperty("total_enrolled") int totalEnrolled,
            @JsonProperty("data_status") RankingDataStatus dataStatus,
            @JsonProperty("generated_at") Instant generatedAt,
            @Schema(description = "Comisiones del alumno para armar el selector; vacía si no tiene comisiones o Courses no las informa")
            @JsonProperty("available_groups") List<GraphDtos.GroupOption> availableGroups,
            @Schema(description = "Criterio de orden del ranking (XP o SCORE)", example = "XP")
            @JsonProperty("ranking_order") RankingOrder rankingOrder,
            @Schema(description = "Roadmap que guarda el ajuste de orden del ranking", nullable = true)
            @JsonProperty("roadmap_id") UUID roadmapId,
            @JsonUnwrapped CourseComparison comparison,
            @JsonUnwrapped PageInfo paging,
            @Schema(description = "Visibilidad configurada para el curso", example = "COMPACT")
            @JsonProperty("visibility") RankingVisibility visibility,
            @JsonProperty("rules") RankingSettings.Rules rules) implements RankingView {

        /** Valor de {@code role} en esta vista. */
        public static final String ROLE = "STUDENT";

        /**
         * Discriminador de la vista.
         * @return siempre {@code STUDENT}
         */
        @JsonProperty("role")
        @Schema(allowableValues = ROLE)
        public String role() {
            return ROLE;
        }
    }

    /**
     * Vista del profesor dueño, ADMIN o GESTOR (RF-RNK-10), toda identificada.
     * @param rows cohorte completa, identificada
     * @param cutoffs puestos de corte; null con menos de 10 inscriptos
     * @param totalEnrolled inscriptos activos de la cohorte
     * @param dataStatus estado de frescura de los datos del ranking
     * @param generatedAt instante en el que se generó la vista
     * @param availableGroups comisiones de la cohorte para el selector (T-45.9)
     * @param rankingOrder criterio de orden del ranking (XP o SCORE, T-45.11)
     * @param roadmapId roadmap que guarda el ajuste de orden para hacerle PATCH
     * @param comparison anonymous XP comparison without an individual percentile
     * @param paging ventana de {@code rows} si se pidió paginar; null si no
     * @param rules umbrales usados para calcular esta vista
     */
    @Schema(name = "StaffRankingView", description = "Ranking para el profesor, ADMIN o GESTOR: identificado")
    record StaffRankingView(
            List<RankingRow> rows,
            @Schema(nullable = true) StaffCutoffs cutoffs,
            @JsonProperty("total_enrolled") int totalEnrolled,
            @JsonProperty("data_status") RankingDataStatus dataStatus,
            @JsonProperty("generated_at") Instant generatedAt,
            @Schema(description = "Comisiones de la cohorte para armar el selector; vacía si no hay comisiones o Courses no las informa")
            @JsonProperty("available_groups") List<GraphDtos.GroupOption> availableGroups,
            @Schema(description = "Criterio de orden del ranking (XP o SCORE)", example = "XP")
            @JsonProperty("ranking_order") RankingOrder rankingOrder,
            @Schema(description = "Roadmap que guarda el ajuste de orden del ranking", nullable = true)
            @JsonProperty("roadmap_id") UUID roadmapId,
            @JsonUnwrapped CourseComparison comparison,
            @JsonUnwrapped PageInfo paging,
            @JsonProperty("rules") RankingSettings.Rules rules) implements RankingView {

        /** Valor de {@code role} en esta vista. */
        public static final String ROLE = "STAFF";


        /**
         * Crea una copia con el nuevo estado de datos conservando el instante original.
         * @param newStatus nuevo estado de frescura
         * @return vista con el estado actualizado
         */
        public StaffRankingView withStatus(RankingDataStatus newStatus) {
            return new StaffRankingView(rows, cutoffs, totalEnrolled, newStatus, generatedAt, availableGroups,
                    rankingOrder, roadmapId, comparison, paging, rules);
        }

        /**
         * Discriminador de la vista.
         * @return siempre {@code STAFF}
         */
        @JsonProperty("role")
        @Schema(allowableValues = ROLE)
        public String role() {
            return ROLE;
        }
    }
}
