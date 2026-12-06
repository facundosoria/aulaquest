package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Respuesta de Accounting a un pedido de reversión de un intento liquidado.
 * @param studentId alumno dueño del intento
 * @param courseId curso / cohorte del intento
 * @param attemptId {@code id_attempt} de Motor
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LiquidationReversalPayload(
        @JsonProperty("student_id") @JsonAlias("studentId") UUID studentId,
        @JsonProperty("course_id") @JsonAlias("courseId") UUID courseId,
        @JsonProperty("attempt_id") @JsonAlias("attemptId") UUID attemptId
) {

    /**
     * Valida los campos que Roadmap necesita para ubicar el intento.
     * No es dato del contrato: se excluye de Jackson.
     * @return {@code true} si están el alumno, el curso y el intento
     */
    @JsonIgnore
    public boolean isComplete() {
        return studentId != null && courseId != null && attemptId != null;
    }
}
