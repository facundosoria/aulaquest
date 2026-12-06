package ar.edu.utn.frc.tup.p4.dtos.integrity.contact;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * HU117: el texto que el profesor le escribe al alumno por la alerta de integridad.
 *
 * <p>Es obligatorio y de 1 a 500 caracteres. Sin texto, 400 con {@code message: integrity.message.required}.</p>
 *
 * @param message el texto para el alumno
 */
@Schema(description = "Mensaje del profesor para el alumno por una alerta de integridad")
public record IntegrityContactRequest(

        @Schema(description = "Texto para el alumno, de 1 a 500 caracteres", example = "Pasa por mi consulta el jueves.")
        @NotBlank(message = "integrity.message.required")
        @Size(max = MAX_MESSAGE_LENGTH, message = "integrity.message.too_long")
        @JsonProperty("message")
        String message) {

    /** El mismo tope que fija la migracion de integrity_contact. */
    private static final int MAX_MESSAGE_LENGTH = 500;
}
