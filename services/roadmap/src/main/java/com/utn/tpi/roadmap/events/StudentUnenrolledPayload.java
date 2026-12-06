package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * Payload de {@code STUDENT_UNENROLLED} que Roadmap necesita para desinscribir.
 * El resto del contrato (matrícula, motivo, quién y cuándo) no se modela:
 * cae en {@code unknownFields} sin romper la deserialización.
 * @param courseCohortId cohorte (Courses, courseCohortId)
 * @param studentId estudiante dado de baja
 * @param unknownFields campos del payload no modelados
 */
public record StudentUnenrolledPayload(
        @JsonProperty("course_cohort_id") @NotNull UUID courseCohortId,
        @JsonProperty("student_id") @NotNull UUID studentId,
        @JsonAnySetter Map<String, Object> unknownFields
) {

    /** Constructor compacto para garantizar mapa no nulo. */
    public StudentUnenrolledPayload {
        if (unknownFields == null) {
            unknownFields = Map.of();
        }
    }

    /**
     * Valida la presencia de los campos que Roadmap necesita para desinscribir.
     * No es dato del contrato: se excluye de Jackson.
     * @return true si {@code courseCohortId} y {@code studentId} están presentes
     */
    @JsonIgnore
    public boolean isComplete() {
        return courseCohortId != null && studentId != null;
    }
}
