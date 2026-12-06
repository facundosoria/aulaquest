package ar.edu.utn.frc.tup.p4.dtos.integrity.contact;

import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU117: el acuse del contacto. {@code notified} dice si la notificacion se encolo para el alumno; con los avisos
 * apagados el contacto queda registrado igual, pero {@code notified} es {@code false}.
 *
 * @param contactId  el contacto guardado
 * @param flagStatus el estado de la alerta despues del contacto: {@code CONTACTED}
 * @param notified   si el evento {@code INTEGRITY_REVIEW_REQUESTED} se escribio en el outbox
 */
@Schema(description = "Acuse del contacto con el alumno")
public record IntegrityContactResponse(
        @Schema(description = "Identificador del contacto registrado")
        @JsonProperty("contact_id")
        UUID contactId,

        @Schema(description = "Estado de la alerta despues del contacto")
        @JsonProperty("flag_status")
        IntegrityFlagStatus flagStatus,

        @Schema(description = "Si la notificacion se encolo para el alumno; false si quedo solo registrada")
        @JsonProperty("notified")
        boolean notified) {
}
