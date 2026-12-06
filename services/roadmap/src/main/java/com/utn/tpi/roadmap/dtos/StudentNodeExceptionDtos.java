package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/**
 * DTOs de las excepciones por alumno de un nodo (endpoints del profesor).
 */
public final class StudentNodeExceptionDtos {

    /** Largo máximo del motivo que escribe el profesor. */
    public static final int NOTE_MAX_LENGTH = 500;

    private StudentNodeExceptionDtos() {
    }

    /**
     * @param availableUntil fin propio de la ventana; null = la del nodo
     * @param allowedRetries intentos permitidos, en lugar de los del nodo; null = nodo
     * @param note motivo opcional; debe venir alguno de los dos valores
     */
    @Schema(name = "StudentNodeExceptionRequest", description = "Excepción de un alumno sobre un nodo")
    public record Request(
            @JsonProperty("available_until")
            @Schema(description = "Fin propio de la ventana del alumno; debe ser futuro. Null = la del nodo",
                    nullable = true, example = "2026-11-20T23:59:59Z") Instant availableUntil,
            @JsonProperty("allowed_retries")
            @Min(0)
            @Schema(description = "Intentos permitidos del alumno; reemplazan los del nodo. Null = los del nodo", nullable = true,
                    example = "2") Integer allowedRetries,
            @JsonProperty("note")
            @Size(max = NOTE_MAX_LENGTH)
            @Schema(description = "Motivo para el registro del profesor", nullable = true) String note) {
    }

    // Excepción tal como la ve el profesor; los campos van en el esquema.
    @Schema(name = "StudentNodeExceptionResponse", description = "Excepción de un alumno sobre un nodo")
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Response(
            @JsonProperty("student_id") UUID studentId,
            @JsonProperty("available_until") Instant availableUntil,
            @JsonProperty("allowed_retries") Integer allowedRetries,
            @JsonProperty("note") String note,
            @JsonProperty("created_by") UUID createdBy,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_by") UUID updatedBy,
            @JsonProperty("updated_at") Instant updatedAt) {

        /**
         * Proyecta la entidad al contrato del profesor.
         * @param entity excepción viva
         * @return la respuesta
         */
        public static Response of(StudentNodeExceptionEntity entity) {
            return new Response(entity.getStudentId(), entity.getAvailableUntil(), entity.getAllowedRetries(),
                    entity.getNote(), entity.getCreatedBy(), entity.getCreatedAt(),
                    entity.getUpdatedBy(), entity.getUpdatedAt());
        }
    }
}
