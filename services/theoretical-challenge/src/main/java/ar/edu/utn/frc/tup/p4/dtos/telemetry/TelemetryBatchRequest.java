package ar.edu.utn.frc.tup.p4.dtos.telemetry;

import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * HU113: lote de hechos capturados durante un intento.
 * @param events eventos del lote
 */
public record TelemetryBatchRequest(
        @NotEmpty List<@NotNull @Valid TelemetryEventRequest> events) {

    /**
     * Hecho individual con sus nombres wire en snake_case.
     * @param seq secuencia creciente del cliente
     * @param type tipo del catálogo
     * @param clientTs instante UTC del cliente
     * @param itemVersionId pregunta activa, si corresponde
     * @param data propiedades propias del tipo de evento
     */
    public record TelemetryEventRequest(
            @NotNull Long seq,
            @NotNull TelemetryEventType type,
            @NotNull @JsonProperty("client_ts") @Schema(description = "Instante UTC ISO-8601 del cliente",
                    type = "string", format = "date-time") String clientTs,
            @JsonProperty("item_version_id") Long itemVersionId,
            @NotNull @Schema(implementation = Object.class,
                    description = "Datos del evento segun su tipo, con claves en snake_case") JsonNode data) {
    }
}
