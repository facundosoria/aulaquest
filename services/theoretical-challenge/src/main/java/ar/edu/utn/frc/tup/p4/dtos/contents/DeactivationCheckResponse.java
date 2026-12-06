package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Estado del chequeo previo a la baja que realiza el Motor.
 * @param allowed si no quedan impedimentos
 * @param reasons codigos de los impedimentos
 * @param openAttempts intentos abiertos
 * @param pendingCorrections correcciones pendientes
 * @param pendingAppeals apelaciones pendientes
 */
public record DeactivationCheckResponse(boolean allowed, List<String> reasons,
        @JsonProperty("open_attempts") long openAttempts,
        @JsonProperty("pending_corrections") long pendingCorrections,
        @JsonProperty("pending_appeals") long pendingAppeals) {
}
