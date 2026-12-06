package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * Payload de ROADMAP_MANDATORY_AVAILABILITY_CHANGED (#252).
 * Informa el conteo de desafíos obligatorios y opcionales disponibles y completados.
 *
 * @param studentId alumno
 * @param courseCohortId cohorte escolar
 * @param mandatoryCompletedCount desafíos obligatorios completados
 * @param mandatoryAvailableCount desafíos obligatorios disponibles
 * @param optionalAvailableCount desafíos opcionales disponibles
 * @param occurredAt instante del cambio
 */
@SuppressWarnings("PMD.CommentSize")
public record RoadmapMandatoryAvailabilityPayload(
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("mandatory_completed_count") int mandatoryCompletedCount,
        @JsonProperty("mandatory_available_count") int mandatoryAvailableCount,
        @JsonProperty("optional_available_count") int optionalAvailableCount,
        @JsonProperty("occurred_at") Instant occurredAt
) {
}
