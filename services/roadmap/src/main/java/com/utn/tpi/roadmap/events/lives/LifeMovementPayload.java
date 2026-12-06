package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Accounting life movements used for recovery projection and badges.
 * @param studentId alumno que movió sus vidas
 * @param courseId curso / cohorte del movimiento
 * @param movementType Accounting movement reason; absent in older events
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LifeMovementPayload(
        @JsonProperty("student_id") @JsonAlias("studentId") UUID studentId,
        @JsonProperty("course_id") @JsonAlias("courseId") UUID courseId,
        @JsonProperty("movement_type") @JsonAlias("movementType") String movementType
) {

    /**
     * Valida los campos que Roadmap necesita para proyectar la recuperación.
     * No es dato del contrato: se excluye de Jackson.
     * @return {@code true} si están el alumno y el curso
     */
    @JsonIgnore
    public boolean isComplete() {
        return studentId != null && courseId != null;
    }
}
