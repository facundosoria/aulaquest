package ar.edu.utn.frc.tup.p4.dtos.integrity.contact;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * HU117: un contacto del historial de una alerta, tal como lo ve el profesor. El historial no guarda si la
 * notificacion salio, asi que este item no lo informa.
 *
 * @param contactId   el contacto guardado
 * @param actorId     el profesor, o administrador, que lo envio
 * @param message     el texto que se le escribio al alumno
 * @param contactedAt el instante en que se envio
 */
@Schema(description = "Contacto del historial de una alerta de integridad")
public record IntegrityContactHistoryItem(
        @Schema(description = "Identificador del contacto")
        @JsonProperty("contact_id")
        UUID contactId,

        @Schema(description = "Profesor o administrador que envio el contacto")
        @JsonProperty("actor_id")
        String actorId,

        @Schema(description = "Texto que se le escribio al alumno")
        @JsonProperty("message")
        String message,

        @Schema(description = "Instante en que se envio el contacto")
        @JsonProperty("contacted_at")
        Instant contactedAt) {
}
