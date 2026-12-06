package ar.edu.utn.frc.tup.p4.events;

import java.time.Instant;

/**
 * CI-67 - Una edicion de una pregunta se clasifico como recalculo (HU48).
 *
 * <p>Es un evento de aplicacion, dentro del proceso: se publica en la misma transaccion que crea
 * la version nueva y solo cuando la edicion es un {@code RECALCULATION}; una errata no publica nada.
 * Lo consume HU53, que inserta la fila {@code recalculo} en esa misma transaccion y la procesa en
 * segundo plano (HU53). No sale a Kafka: una nota final que cambia se rectifica con HU54.</p>
 *
 * @param itemId            la pregunta editada
 * @param previousVersionId la version vigente antes de editar
 * @param newVersionId      la version que creo la edicion
 * @param authorId          el profesor que edito, que es el dueno de la pregunta
 * @param reason            el motivo de la edicion, o {@code null} si el pedido no lo trajo
 * @param requestedAt       el instante de la edicion
 */
public record RecalculationRequired(Long itemId, Long previousVersionId, Long newVersionId, String authorId,
                                    String reason, Instant requestedAt) {
}
