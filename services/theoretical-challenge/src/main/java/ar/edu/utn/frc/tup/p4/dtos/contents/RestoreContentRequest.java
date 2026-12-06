package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Version elegida, que se copia sin reactivar su fila.
 * @param contentId version del mismo desafio
 * @param historyId entrada del historial elegida, opcional: sus puntajes (el snapshot {@code after}) son los que se
 *                  restauran. Sin ella, se usan los puntajes actuales de la version. Hace falta porque los cambios de
 *                  puntajes se hacen sobre la misma version: varias entradas comparten {@code contentId}
 */
public record RestoreContentRequest(@NotNull @JsonProperty("content_id") UUID contentId,
                                    @JsonProperty("history_id") Long historyId) {
}
