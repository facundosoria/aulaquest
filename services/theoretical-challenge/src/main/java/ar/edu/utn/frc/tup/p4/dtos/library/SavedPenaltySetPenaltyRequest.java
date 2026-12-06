package ar.edu.utn.frc.tup.p4.dtos.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Penalizaciones (2026-11-12) - Una penalizacion de un conjunto para guardar. Las reglas las aplica el conjunto entero
 * ({@code SavedPenaltySetPenalties}), igual que en la pregunta.
 *
 * <p>Funciona como un criterio de una rubrica guardada: sin {@code saved_penalty_id}, la penalizacion se guarda
 * tambien suelta; con el, el conjunto usa esa penalizacion (su version vigente si el texto es el mismo, o una nueva si
 * cambio). Si el texto cambio sobre una version que ya no es la vigente, es 409 {@code library.penalty.version_stale}.</p>
 *
 * @param savedPenaltyId      la penalizacion guardada que usa, o {@code null} para una nueva
 * @param savedPenaltyVersion la version de la que partio, obligatoria con {@code saved_penalty_id}
 * @param key                 la clave de la penalizacion
 * @param name                el nombre visible
 * @param description         que regla tiene que cumplir la respuesta
 * @param weight              el porcentaje de la pregunta que descuenta, mayor que 0 y hasta 100, con hasta 2 decimales
 */
@Schema(description = "Penalizaciones: penalizacion de un conjunto guardado")
public record SavedPenaltySetPenaltyRequest(
        @Schema(description = "Penalizacion guardada que usa; sin ella, se guarda tambien suelta. Al editar un "
                + "conjunto, reenviar la que devolvio, o se vuelve a guardar suelta", nullable = true)
        @JsonProperty("saved_penalty_id") UUID savedPenaltyId,
        @Schema(description = "Version de la penalizacion guardada de la que partio; obligatoria con saved_penalty_id. "
                + "Si el texto cambio y no es la vigente, 409 library.penalty.version_stale", nullable = true,
                example = "1")
        @JsonProperty("saved_penalty_version") Integer savedPenaltyVersion,
        @Schema(description = "Clave de la penalizacion: minusculas, digitos y _, de 1 a 40", example = "sin_ejemplo")
        String key,
        @Schema(description = "Nombre visible, hasta 100 caracteres", example = "Sin ejemplo") String name,
        @Schema(description = "Que regla tiene que cumplir la respuesta, hasta 1000 caracteres") String description,
        @Schema(description = "Porcentaje de la pregunta que descuenta si no se cumple, mayor que 0, hasta 2 decimales; "
                + "los del conjunto suman hasta 100", example = "30")
        BigDecimal weight) {

    /**
     * La misma penalizacion con la forma de un criterio de rubrica: la biblioteca guarda los dos tipos igual.
     *
     * @return el elemento como criterio de rubrica
     */
    SavedRubricCriterionRequest asEntry() {
        return new SavedRubricCriterionRequest(savedPenaltyId, savedPenaltyVersion, key, name, description, weight);
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedPenaltySetPenaltyRequest[savedPenaltyId=" + savedPenaltyId + ", savedPenaltyVersion="
                + savedPenaltyVersion + ", weight=" + weight + ", textos=omitidos]";
    }
}
