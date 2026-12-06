package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Payload de {@code BADGE_AWARDED} (T-21.2); la fecha viaja en el envelope.
 * @param courseCohortId cohorte
 * @param studentId estudiante
 * @param badgeId insignia otorgada
 */
public record BadgeAwardedPayload(
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("badge_id") UUID badgeId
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
