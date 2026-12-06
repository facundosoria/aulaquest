package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Payload del evento {@code NODE_COMPLETED} para el bus de eventos (P-09).
 *
 * @param courseCohortId identificador de la cohorte
 * @param studentId identificador del estudiante
 * @param nodeId identificador del nodo completado
 * @param challengeId identificador del desafío superado
 * @param sectionId identificador de la sección contenedora
 */
@SuppressWarnings("PMD.CommentSize")
public record NodeCompletedPayload(
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("node_id") UUID nodeId,
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("section_id") UUID sectionId
) {
    /**
     * Nombre anterior de la cohorte. Deprecado: se quita cuando los
     * consumidores migren a {@code course_cohort_id}.
     * @return la misma cohorte
     */
    @JsonProperty(value = "course_id", access = JsonProperty.Access.READ_ONLY)
    public UUID legacyCourseId() {
        return courseCohortId;
    }
}
