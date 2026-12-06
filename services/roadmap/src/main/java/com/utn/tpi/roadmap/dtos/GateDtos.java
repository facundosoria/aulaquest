package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.models.AiPolicy;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Resultado del gate de HU-15 evaluado por {@code GateService}.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GateDtos {

    /**
     * Tipo de intento que el Motor debe crear, derivado del tipo de nodo y de la
     * política de vidas (HU-48, T6). {@code LLM} significa que el intento no
     * consume una vida: es un perfil de vidas, no una IA (la IA del intento viaja
     * aparte, como {@code llm_allowed}). {@code EXAM} lo fija el tipo de nodo.
     */
    enum AttemptType {

        /** Desafío común: consume vidas como cualquier intento. */
        NORMAL,

        /** Desafío de recuperación de vida. */
        LIVES,

        /** Desafío LLM: no exige vidas. */
        LLM,

        /**
         * Examen: se rinde siempre, sin vida. El Motor no reserva vidas para
         * este intento, así que el nodo nunca se bloquea por falta de vidas.
         */
        EXAM;

        /**
         * Deriva el tipo de intento del nodo evaluado.
         * @param type tipo de nodo
         * @param livesPolicy política de vidas del nodo
         * @return {@code EXAM} para un nodo de tipo examen, sin importar su
         *         política; si no, el tipo de intento de la política
         */
        public static AttemptType of(NodeType type, LivesPolicy livesPolicy) {
            if (type == NodeType.EXAM) {
                return EXAM;
            }
            return from(livesPolicy);
        }

        /**
         * Deriva el tipo de intento de la política de vidas del nodo.
         * @param livesPolicy política de vidas del nodo
         * @return {@code NORMAL} para {@code STANDARD}, {@code LIVES} para
         *         {@code RECOVERY} y {@code LLM} para {@code LLM}
         */
        public static AttemptType from(LivesPolicy livesPolicy) {
            if (livesPolicy == LivesPolicy.RECOVERY) {
                return LIVES;
            }
            if (livesPolicy == LivesPolicy.LLM) {
                return LLM;
            }
            return NORMAL;
        }
    }

    /**
     * Modalidad del desafío del Motor que abre el nodo (#377): con ella el alumno
     * elige la pantalla del intento sin leer el desafío, que es una lectura de staff.
     */
    enum ChallengeType {

        /** Desafío teórico del Motor. */
        THEORETICAL,

        /** Desafío práctico del Motor. */
        PRACTICAL;

        /**
         * Deriva la modalidad de un tipo de nodo de desafío.
         * @param type tipo de nodo, o del desafío traducido a nodo
         * @return la modalidad, o {@code null} si el tipo no es un desafío
         */
        public static ChallengeType of(NodeType type) {
            if (type == NodeType.THEORETICAL_CHALLENGE) {
                return THEORETICAL;
            }
            if (type == NodeType.PRACTICAL_CHALLENGE) {
                return PRACTICAL;
            }
            return null;
        }
    }

    /**
     * @param eligible {@code true} si el motor puede crear el intento
     * @param reason motivo funcional bloqueante; {@code null} si está habilitado
     * @param challengeId desafío del Motor asociado al nodo; {@code null} si no tiene
     * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
     * @param mandatory {@code true} si el nodo es obligatorio en ese curso
     * @param courseCohortId cohorte autorizada por Roadmap para la evaluación del nodo
     * @param isExam {@code true} si el nodo evaluado es de tipo examen (NodeType.EXAM)
     * @param customParameters parámetros efectivos del nodo para el Motor; {@code null} en
     *        decisiones internas que no pasan por el resolver
     * @param aiAllowed permiso efectivo de IA: cohorte habilitada en Courses y nodo marcado
     * @param aiPolicy override de IA del nodo (NONE, SOCRATIC_TUTOR, ASSISTED, AGENT); {@code null} = hereda
     * @param aiRoles asistentes que pide el nodo; {@code null} = hereda los del desafío
     * @param courseSectionId sección de Cursos a la que está anclada la unidad del nodo; {@code null} en
     *        unidades manuales. Solo informativo: no interviene en ninguna regla de elegibilidad
     * @param challengeType modalidad del desafío que abre el nodo; {@code null} si el nodo no tiene
     *        desafío o si el Motor no informó la de un examen. Solo informativo
     * @param studentException excepción viva del alumno en el nodo; {@code null} si no tiene
     * @param effectiveUntil fin efectivo de la ventana del alumno; {@code null} = sin cierre
     */
    @Schema(name = "GateEligibilityResponse", description = "Decisión idempotente del gate de Roadmap")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record GateEvaluation(
            @Schema(description = "Indica si el motor puede crear el intento", example = "true") boolean eligible,
            @Schema(description = "Motivo funcional; null cuando eligible es true", nullable = true,
                    allowableValues = {"not_enrolled", "course_archived",
                            "content_not_read", "prerequisite_pending", "unit_prerequisite_pending", "no_lives",
                            "group_restricted", "date_restricted",
                            "lives_available", "origin_unavailable", "challenge_unavailable"},
                    example = "prerequisite_pending") GateReason reason,
            @JsonProperty("challenge_id")
            @Schema(description = "Desafío del Motor asociado al nodo; null si el nodo no tiene desafío",
                    nullable = true, example = "3f2504e0-4f89-11d3-9a0c-0305e82c3301") UUID challengeId,
            @JsonProperty("attempt_type")
            @Schema(description = "Tipo de intento derivado del nodo: EXAM para un examen, que se rinde siempre "
                    + "sin vida; si no, el de su política de vidas",
                    allowableValues = {"NORMAL", "LIVES", "LLM", "EXAM"}, example = "NORMAL") AttemptType attemptType,
            @JsonProperty("is_mandatory")
            @Schema(description = "Si el nodo es obligatorio en ese curso; el Motor lo usa para el fallback de "
                    + "monedas y el flag mandatory de CHALLENGE_COMPLETED", example = "true") boolean mandatory,
            @JsonProperty("course_cohort_id")
            @Schema(description = "Cohorte autorizada por Roadmap para la evaluación del nodo",
                    example = "8c8b51c8-3b4d-4aeb-b86f-023fc6e7c12d") UUID courseCohortId,
            @JsonProperty("is_exam")
            @Schema(description = "Indica si el nodo evaluado es de tipo examen",
                    nullable = true, example = "false") Boolean isExam,
            @JsonProperty("custom_parameters")
            @Schema(description = "Parámetros efectivos del nodo para el Motor; null = no resueltos",
                    nullable = true) ChallengeParameters customParameters,
            @JsonProperty("ai_allowed")
            @Schema(description = "Permiso efectivo de IA del nodo: la cohorte lo habilita en Courses y el nodo "
                    + "está marcado para IA. Nunca se omite; ante una política ausente o inaccesible es false",
                    example = "false") boolean aiAllowed,
            @JsonProperty("ai_policy")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Override de IA del nodo: NONE, SOCRATIC_TUTOR, ASSISTED o AGENT. Solo viaja "
                    + "cuando el nodo fija su propia política; null = el nodo hereda el tutor del desafío, que "
                    + "resuelve el Motor. Ante una política inaccesible, un nodo apagado o una cohorte sin IA es NONE",
                    nullable = true,
                    allowableValues = {AiPolicy.NONE_WIRE, "SOCRATIC_TUTOR", "ASSISTED", "AGENT"},
                    example = AiPolicy.NONE_WIRE) AiPolicy aiPolicy,
            @JsonProperty("ai_roles")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Asistentes que el nodo pide (TUTOR, CORRECTOR); null = hereda los del desafío, "
                    + "lista vacía = ninguno", nullable = true) List<String> aiRoles,
            @JsonProperty("course_section_id")
            @Schema(description = "Sección de Cursos a la que está anclada la unidad del nodo; null en unidades "
                    + "manuales. Solo informativo: no cambia la elegibilidad",
                    nullable = true, example = "b1e2c3d4-0005-4a00-8000-000000000005") UUID courseSectionId,
            @JsonProperty("challenge_type")
            @Schema(description = "Modalidad del desafío que abre el nodo, para que el alumno elija la pantalla "
                    + "del intento; null si el nodo no tiene desafío o si el Motor no informó la de un examen. "
                    + "Solo informativo: no cambia la elegibilidad",
                    nullable = true, allowableValues = {"THEORETICAL", "PRACTICAL"},
                    example = "THEORETICAL") ChallengeType challengeType,
            @JsonProperty("student_exception")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Excepción viva del alumno en este nodo: fin propio de la ventana e "
                    + "intentos permitidos. Null si no hay excepción. Solo informativo para el alumno; "
                    + "el Motor la usa por effective_until y custom_parameters.allowed_retries",
                    nullable = true) StudentException studentException,
            @JsonProperty("effective_until")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Fin efectivo de la ventana del alumno: available_until de su excepción si la hay; "
                    + "si no, el corte de sección y nodo. Null = sin cierre",
                    nullable = true, example = "2026-11-20T23:59:59Z") Instant effectiveUntil) {


        /**
         * Resultado habilitado con indicador de examen.
         * @param challengeId desafío del Motor
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio
         * @param courseCohortId cohorte autorizada
         * @param isExam si el nodo es de tipo examen
         * @return decisión sin motivo bloqueante
         */
        public static GateEvaluation allowed(UUID challengeId, AttemptType attemptType, boolean mandatory,
                                             UUID courseCohortId, Boolean isExam) {
            return new GateEvaluation(true, null, challengeId, attemptType, mandatory, courseCohortId, isExam,
                    null, false, AiPolicy.NONE, null, null, null, null, null);
        }

        /**
         * Resultado habilitado.
         * @param challengeId desafío del Motor asociado al nodo; puede ser {@code null}
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio en el curso
         * @param courseCohortId cohorte autorizada por Roadmap
         * @return decisión sin motivo bloqueante
         */
        public static GateEvaluation allowed(UUID challengeId, AttemptType attemptType, boolean mandatory,
                                             UUID courseCohortId) {
            return allowed(challengeId, attemptType, mandatory, courseCohortId, null);
        }

        /**
         * Resultado habilitado sin cohorte explícita.
         * @param challengeId desafío del Motor asociado al nodo; puede ser {@code null}
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio en el curso
         * @return decisión sin motivo bloqueante
         */
        public static GateEvaluation allowed(UUID challengeId, AttemptType attemptType, boolean mandatory) {
            return allowed(challengeId, attemptType, mandatory, null, null);
        }

        /**
         * Resultado bloqueado con indicador de examen.
         * @param reason motivo bloqueante
         * @param challengeId desafío del Motor
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio
         * @param courseCohortId cohorte autorizada
         * @param isExam si el nodo es de tipo examen
         * @return decisión no habilitada
         */
        public static GateEvaluation blocked(GateReason reason, UUID challengeId, AttemptType attemptType,
                                             boolean mandatory, UUID courseCohortId, Boolean isExam) {
            return new GateEvaluation(false, reason, challengeId, attemptType, mandatory, courseCohortId, isExam,
                    null, false, AiPolicy.NONE, null, null, null, null, null);
        }

        /**
         * Copia la decisión agregando los parámetros efectivos resueltos para el Motor.
         * Es aditivo: el resto de los campos queda igual.
         * @param parameters parámetros del nodo; puede ser {@code null}
         * @return la misma decisión con {@code custom_parameters}
         */
        public GateEvaluation withChallengeParameters(ChallengeParameters parameters) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, parameters, aiAllowed, aiPolicy, aiRoles, courseSectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con los asistentes de IA que el nodo pide. Es aditivo: no altera
         * elegibilidad, motivo ni parámetros.
         * @param roles asistentes del nodo; {@code null} = hereda los del desafío
         * @return la misma decisión con {@code ai_roles}
         */
        public GateEvaluation withAiRoles(List<String> roles) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, aiPolicy, roles, courseSectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con el permiso efectivo de IA del nodo (#332).
         * Es aditivo: no altera elegibilidad, motivo ni parámetros.
         * @param allowed si el nodo admite IA según la cohorte y el nodo
         * @return la misma decisión con {@code ai_allowed}
         */
        public GateEvaluation withAiAllowed(boolean allowed) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, allowed, aiPolicy, aiRoles, courseSectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con la política efectiva de IA del nodo. Es aditivo: no altera
         * elegibilidad, motivo ni parámetros.
         * @param policy override del nodo; {@code null} = el nodo hereda el tutor del desafío
         * @return la misma decisión con {@code ai_policy}
         */
        public GateEvaluation withAiPolicy(AiPolicy policy) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, policy, aiRoles,
                    courseSectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con el desafío que abrirá el intento. Un nodo de recuperación rota
         * sobre los desafíos de la cohorte, así que el gate puede nombrar otro que el del nodo.
         * Es aditivo: no altera elegibilidad, motivo ni parámetros.
         * @param selectedChallengeId desafío elegido para el intento
         * @return la misma decisión con {@code challenge_id}
         */
        public GateEvaluation withChallengeId(UUID selectedChallengeId) {
            return new GateEvaluation(eligible, reason, selectedChallengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, aiPolicy, aiRoles, courseSectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con la sección de Cursos de la unidad del nodo. Es aditivo y solo
         * informativo: no altera elegibilidad, motivo ni parámetros.
         * @param sectionId sección de Cursos; {@code null} en unidades manuales
         * @return la misma decisión con {@code course_section_id}
         */
        public GateEvaluation withCourseSectionId(UUID sectionId) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, aiPolicy, aiRoles, sectionId, challengeType,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con la modalidad del desafío que abre el nodo (#377). Es aditivo y
         * solo informativo: no altera elegibilidad, motivo ni parámetros.
         * @param type modalidad del desafío; {@code null} si no se conoce
         * @return la misma decisión con {@code challenge_type}
         */
        public GateEvaluation withChallengeType(ChallengeType type) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, aiPolicy, aiRoles, courseSectionId, type,
                    studentException, effectiveUntil);
        }

        /**
         * Copia la decisión con la excepción viva del alumno y el fin efectivo de su ventana. Es aditivo:
         * no altera elegibilidad ni motivo; el motivo lo decide el gate antes.
         * @param exception excepción del alumno; {@code null} si no hay
         * @param until fin efectivo de la ventana; {@code null} = sin cierre
         * @return la misma decisión con {@code student_exception} y {@code effective_until}
         */
        public GateEvaluation withStudentWindow(StudentException exception, Instant until) {
            return new GateEvaluation(eligible, reason, challengeId, attemptType, mandatory, courseCohortId,
                    isExam, customParameters, aiAllowed, aiPolicy, aiRoles, courseSectionId, challengeType,
                    exception, until);
        }

        /**
         * Resultado bloqueado por una regla funcional.
         * @param reason motivo del vocabulario v3
         * @param challengeId desafío del Motor asociado al nodo; puede ser {@code null}
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio en el curso
         * @param courseCohortId cohorte autorizada por Roadmap
         * @return decisión no habilitada
         */
        public static GateEvaluation blocked(GateReason reason, UUID challengeId, AttemptType attemptType,
                                             boolean mandatory, UUID courseCohortId) {
            return blocked(reason, challengeId, attemptType, mandatory, courseCohortId, null);
        }

        /**
         * Resultado bloqueado por una regla funcional sin cohorte explícita.
         * @param reason motivo del vocabulario v3
         * @param challengeId desafío del Motor asociado al nodo; puede ser {@code null}
         * @param attemptType tipo de intento derivado del tipo de nodo y de su política de vidas
         * @param mandatory si el nodo es obligatorio en el curso
         * @return decisión no habilitada
         */
        public static GateEvaluation blocked(GateReason reason, UUID challengeId, AttemptType attemptType,
                                             boolean mandatory) {
            return blocked(reason, challengeId, attemptType, mandatory, null, null);
        }
    }

    /**
     * Excepción de un alumno sobre un nodo, tal como la lee el gate: solo lo que decide la ventana y los
     * reintentos. La nota y la auditoría no viajan en el gate.
     * @param availableUntil fin propio de la ventana del alumno; {@code null} = la del nodo
     * @param allowedRetries intentos permitidos del alumno, que reemplazan los del nodo; {@code null} = los del nodo
     */
    @Schema(name = "StudentException", description = "Excepción viva del alumno sobre el nodo")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    record StudentException(
            @JsonProperty("available_until")
            @Schema(description = "Fin propio de la ventana del alumno; null = la del nodo", nullable = true,
                    example = "2026-11-20T23:59:59Z") Instant availableUntil,
            @JsonProperty("allowed_retries")
            @Schema(description = "Intentos permitidos del alumno; reemplazan los del nodo. Null = los del nodo", nullable = true,
                    example = "2") Integer allowedRetries) {
    }

    /**
     * Permiso efectivo de IA de un nodo para el flujo de autoría (#332).
     * @param aiAllowed {@code true} solo si la cohorte habilita IA en Courses y el nodo está marcado
     * @param aiPolicy override de IA del nodo; {@code NONE} si no hay IA; {@code null} si el nodo hereda
     * @param aiRoles asistentes que pide el nodo; {@code null} = hereda los del desafío
     */
    @Schema(name = "NodeAiPolicy", description = "Permiso efectivo de IA del nodo para el flujo de autoría")
    record NodeAiPolicy(
            @JsonProperty("ai_allowed")
            @Schema(description = "Permiso efectivo de IA; false si la cohorte o el nodo no lo habilitan",
                    example = "false") boolean aiAllowed,
            @JsonProperty("ai_policy")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Override del nodo: NONE, SOCRATIC_TUTOR, ASSISTED o AGENT; null = el nodo "
                    + "hereda el tutor del desafío",
                    nullable = true,
                    allowableValues = {AiPolicy.NONE_WIRE, "SOCRATIC_TUTOR", "ASSISTED", "AGENT"},
                    example = AiPolicy.NONE_WIRE) AiPolicy aiPolicy,
            @JsonProperty("ai_roles")
            @JsonInclude(JsonInclude.Include.ALWAYS)
            @Schema(description = "Asistentes que el nodo pide; null = hereda los del desafío, lista vacía = ninguno",
                    nullable = true) List<String> aiRoles) {
    }

    /**
     * Representación documental del envelope exitoso que agrega la plataforma.
     * @param data decisión funcional del Gate
     * @param message mensaje opcional del envelope
     * @param success indica que la operación HTTP fue exitosa
     * @param timestamp instante de creación del envelope
     */
    @Schema(name = "GateEligibilityEnvelope",
            description = "Envelope de plataforma para una decisión exitosa del Gate")
    record GateEnvelope(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) GateEvaluation data,
            @Schema(nullable = true, example = "null") String message,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "true") boolean success,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "date-time",
                    example = "2026-09-26T18:00:00Z") String timestamp) {
    }
}
