package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * CI-76: confirmacion sin devolver respuestas ni datos de correccion.
 * @param savedAt instante UTC del guardado
 */
public record DraftSavedResponse(@JsonProperty("saved_at") Instant savedAt) {
}
