package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.UUID;

/**
 * Payload de {@code COURSE_COHORT_ARCHIVED} que Roadmap necesita para archivar.
 * El resto del contrato (curso base, momento) no se modela: cae en
 * {@code unknownFields} sin romper la deserialización.
 * @param courseCohortId cohorte archivada (Courses, courseCohortId)
 * @param unknownFields campos del payload no modelados
 */
public record CourseCohortArchivedPayload(
        @JsonProperty("course_cohort_id") @NotNull UUID courseCohortId,
        @JsonAnySetter Map<String, Object> unknownFields
) {

    /** Constructor compacto para garantizar mapa no nulo. */
    public CourseCohortArchivedPayload {
        if (unknownFields == null) {
            unknownFields = Map.of();
        }
    }

    /**
     * Valida la presencia del campo que Roadmap necesita para archivar.
     * No es dato del contrato: se excluye de Jackson.
     * @return true si {@code courseCohortId} está presente
     */
    @JsonIgnore
    public boolean isComplete() {
        return courseCohortId != null;
    }
}
