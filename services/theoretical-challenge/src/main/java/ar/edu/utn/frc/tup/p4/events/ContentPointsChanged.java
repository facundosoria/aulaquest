package ar.edu.utn.frc.tup.p4.events;

import java.time.Instant;
import java.util.UUID;

/**
 * HU53: ponderacion guardada; el listener participa de la misma transaccion.
 * @param contentId contenido
 * @param actorId profesor autorizado
 * @param requestedAt instante original
 */
public record ContentPointsChanged(UUID contentId, String actorId, Instant requestedAt) {
}

