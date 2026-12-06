package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.EditClassification;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * HU51 (CI-66, CI-72): lo que cambiaria una edicion si se guardara, sin guardar nada (CA1).
 *
 * <p>La cantidad es una estimacion: HU53 cuenta las entregas reales al registrar el recalculo, y entre la
 * vista y el guardado puede entrar o cerrarse alguna.</p>
 *
 * @param editClassification   la clasificacion que tendria la edicion (HU48)
 * @param estimatedSubmissions las entregas que se recalcularian; 0 en una errata
 * @param requeuedAnswers      las respuestas que volverian a la cola de correccion del profesor
 * @param affectedContents     todos los contenidos vivos que usan la pregunta, de mas a menos entregas (0 si no tienen)
 */
@Schema(description = "HU51: impacto estimado de una edicion. No crea version, auditoria ni recalculo.")
public record ItemImpactResponse(
        @JsonProperty("edit_classification")
        @Schema(description = "ERRATUM (no recalcula ni pide confirmacion) o RECALCULATION (pide confirmacion)")
        EditClassification editClassification,
        @JsonProperty("estimated_submissions")
        @Schema(description = "Entregas que se recalcularian (estimacion); 0 en una errata")
        int estimatedSubmissions,
        @JsonProperty("requeued_answers")
        @Schema(description = "Respuestas que volverian a la cola de correccion del profesor. Hoy siempre 0: "
                + "el recalculo (HU53) conserva los puntajes manuales y no encola respuestas")
        int requeuedAnswers,
        @JsonProperty("affected_contents")
        @Schema(description = "Todos los contenidos vivos que usan la pregunta, con su curso y cantidad de entregas "
                + "(0 si todavia no tienen); vacio en una errata")
        List<AffectedContentResponse> affectedContents) {

    /**
     * Si la edicion recalcula algo: una recalculacion y al menos un contenido que usa la pregunta. Una pregunta del
     * banco que solo tienen copias en los desafios no recalcula nada (las copias son otras preguntas), y el front la
     * guarda sin el aviso. {@code edit_classification} no cambia.
     *
     * @return {@code true} si hay contenidos que recalcular
     */
    @JsonProperty("recalculates")
    @Schema(description = "true si la edicion recalcula contenidos (hay al menos uno que usa la pregunta). false: no hay "
            + "nada que recalcular, el front guarda sin el aviso. Con false el PUT igual pide recalculation_confirmed=true "
            + "(CI-66), asi que hay que mandarlo sin mostrar el panel")
    public boolean recalculates() {
        return editClassification == EditClassification.RECALCULATION && !affectedContents().isEmpty();
    }
}
