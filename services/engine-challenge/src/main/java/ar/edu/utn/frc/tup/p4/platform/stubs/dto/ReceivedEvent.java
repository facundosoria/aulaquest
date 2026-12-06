package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.Map;

/** Event stored by the development event-bus stub.
 * @param evento event payload
 * @param recibidoEn arrival timestamp
 */
public record ReceivedEvent(
        Map<String, Object> evento,
        @JsonProperty("recibido_en")
        OffsetDateTime recibidoEn) {
}
