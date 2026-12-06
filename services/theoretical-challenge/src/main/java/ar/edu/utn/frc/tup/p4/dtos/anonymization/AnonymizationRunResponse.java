package ar.edu.utn.frc.tup.p4.dtos.anonymization;

import ar.edu.utn.frc.tup.p4.entities.AnonymizationRunEntity;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * El resumen de una ejecucion de la anonimizacion (HU19): lo que devuelve el lote y cada fila del
 * historial.
 *
 * <p>Solo lleva conteos. Ni los identificadores originales ni los codigos nuevos aparecen en la
 * respuesta (D12): el ADMIN ya conoce los originales porque los mando, y devolver los codigos nuevos
 * junto a ellos seria entregar la tabla de correspondencia que el CA3 prohibe.</p>
 *
 * @param runId              identificador de la ejecucion
 * @param executedBy         el ADMIN que la ejecuto
 * @param executedAt         cuando se ejecuto, en UTC (CI-76)
 * @param retentionYears     el plazo de retencion con el que se valido el lote (D13)
 * @param requestedStudents  alumnos distintos pedidos
 * @param anonymizedStudents alumnos que tenian intentos y quedaron anonimizados
 * @param anonymizedAttempts intentos que cambiaron de identificador
 */
@Schema(description = "Resumen de una ejecucion de la anonimizacion, sin identificadores de alumnos")
public record AnonymizationRunResponse(

        @Schema(description = "Identificador de la ejecucion")
        @JsonProperty("run_id")
        UUID runId,

        @Schema(description = "El ADMIN que ejecuto el proceso")
        @JsonProperty("executed_by")
        String executedBy,

        @Schema(description = "Cuando se ejecuto, en UTC", example = "2031-03-01T03:00:00Z")
        @JsonProperty("executed_at")
        Instant executedAt,

        @Schema(description = "Plazo de retencion, en anos, con el que se valido el lote", example = "5")
        @JsonProperty("retention_years")
        int retentionYears,

        @Schema(description = "Alumnos distintos pedidos en el lote", example = "10")
        @JsonProperty("requested_students")
        int requestedStudents,

        @Schema(description = "Alumnos que tenian intentos y quedaron anonimizados; los que no tenian nada "
                + "que anonimizar (o ya estaban anonimizados) no suman", example = "8")
        @JsonProperty("anonymized_students")
        int anonymizedStudents,

        @Schema(description = "Intentos que cambiaron de identificador", example = "27")
        @JsonProperty("anonymized_attempts")
        int anonymizedAttempts) {

    /**
     * Arma el resumen a partir de la fila guardada.
     *
     * @param run la ejecucion registrada
     * @return el resumen, igual al que se guardo
     */
    public static AnonymizationRunResponse of(final AnonymizationRunEntity run) {
        return new AnonymizationRunResponse(run.getId(), run.getExecutedBy(), run.getExecutedAt(),
                run.getRetentionYears(), run.getRequestedStudents(), run.getAnonymizedStudents(),
                run.getAnonymizedAttempts());
    }
}
