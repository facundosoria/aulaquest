package ar.edu.utn.frc.tup.p4.dtos.library;

import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Penalizaciones (2026-11-12) - Un conjunto de penalizaciones de la biblioteca, en su version vigente. Para cargarlo
 * en una pregunta, el front copia las penalizaciones con su porcentaje y guarda {@code id} y {@code version} en
 * {@code saved_penalty_set_ref}, y la penalizacion guardada de cada una en {@code penalties[i].saved_penalty_ref}.
 *
 * @param id          el conjunto guardado
 * @param version     su version vigente
 * @param name        el nombre visible
 * @param description para que sirve, o {@code null}
 * @param penalties   sus penalizaciones, en orden
 * @param updatedAt   cuando se escribio la version vigente
 */
@Schema(description = "Penalizaciones: conjunto de penalizaciones de la biblioteca del curso, en su version vigente. "
        + "Solo para docentes del curso")
public record SavedPenaltySetResponse(
        @Schema(description = "Id del conjunto guardado") UUID id,
        @Schema(description = "Version vigente, desde 1", example = "1") int version,
        @Schema(description = "Nombre visible", example = "Formato del informe") String name,
        @Schema(description = "Para que sirve", types = {SchemaTypes.STRING, SchemaTypes.NULL}) String description,
        @Schema(description = "Sus penalizaciones, en orden") List<Penalty> penalties,
        @Schema(description = "Cuando se escribio la version vigente")
        @JsonProperty("updated_at") Instant updatedAt) {

    /**
     * El conjunto desde la rubrica guardada con la que la biblioteca lo representa.
     *
     * @param entry la rubrica de tipo penalizacion
     * @return el conjunto
     */
    public static SavedPenaltySetResponse of(final SavedRubricResponse entry) {
        return new SavedPenaltySetResponse(entry.id(), entry.version(), entry.name(), entry.description(),
                entry.criteria().stream().map(Penalty::of).toList(), entry.updatedAt());
    }

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedPenaltySetResponse[id=" + id + ", version=" + version + ", penalties="
                + (penalties == null ? 0 : penalties.size()) + ", textos=omitidos]";
    }

    /**
     * Una penalizacion del conjunto, con la version de la penalizacion suelta que usa.
     *
     * @param savedPenaltyId      la penalizacion guardada
     * @param savedPenaltyVersion la version que usa el conjunto
     * @param key                 la clave
     * @param name                el nombre visible
     * @param description         que regla tiene que cumplir la respuesta
     * @param weight              el porcentaje de la pregunta que descuenta
     */
    @Schema(name = "SavedPenaltySetPenaltyResponse", description = "Penalizaciones: penalizacion de un conjunto "
            + "guardado")
    public record Penalty(
            @Schema(description = "Id de la penalizacion guardada")
            @JsonProperty("saved_penalty_id") UUID savedPenaltyId,
            @Schema(description = "Version de la penalizacion que usa el conjunto", example = "1")
            @JsonProperty("saved_penalty_version") int savedPenaltyVersion,
            @Schema(description = "Clave de la penalizacion", example = "sin_ejemplo") String key,
            @Schema(description = "Nombre visible", example = "Sin ejemplo") String name,
            @Schema(description = "Que regla tiene que cumplir la respuesta") String description,
            @Schema(description = "Porcentaje de la pregunta que descuenta", example = "30") BigDecimal weight) {

        private static Penalty of(final SavedRubricCriterionResponse entry) {
            return new Penalty(entry.savedCriterionId(), entry.savedCriterionVersion(), entry.key(), entry.name(),
                    entry.description(), entry.weight());
        }

        /**
         * Sin textos: son criterio del docente y no van a los logs.
         *
         * @return una representacion sin textos
         */
        @Override
        public String toString() {
            return "Penalty[savedPenaltyId=" + savedPenaltyId + ", weight=" + weight + ", textos=omitidos]";
        }
    }
}
