package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import org.hibernate.validator.constraints.CodePointLength;

/**
 * Re-analisis - Lo que el profesor puede mandar al pedir un nuevo analisis de la IA. El cuerpo es opcional.
 *
 * <p>La aclaracion se recorta al construir el pedido, asi el tope se mide sobre el texto recortado, como fija el
 * contrato; una vacia equivale a no mandarla. Nunca va a un log: el {@code toString} solo dice si vino.</p>
 *
 * @param teacherContext la aclaracion para la IA, o {@code null}
 */
@Schema(description = "Aclaracion opcional del profesor para el nuevo analisis de la IA")
public record ReanalyzeRequest(

        @Schema(description = "Aclaracion para la IA sobre esta respuesta, hasta 1000 caracteres despues de recortar "
                + "los espacios. Vacia equivale a no mandarla. Orienta a la IA pero no cambia las reglas, el formato "
                + "ni el rango del puntaje; no la ve el alumno y no vuelve en ninguna respuesta", nullable = true,
                example = "Tene en cuenta que el enunciado pedia solo dos ejemplos",
                maxLength = ReanalyzeRequest.MAX_CONTEXT_LENGTH)
        @CodePointLength(max = ReanalyzeRequest.MAX_CONTEXT_LENGTH, message = "correction.teacher_context.too_long")
        @JsonProperty("teacher_context")
        String teacherContext) {

    /** El largo maximo de la aclaracion, despues de recortarla (contrato comun LLM / Teoricos). */
    public static final int MAX_CONTEXT_LENGTH = 1000;

    /**
     * Recorta la aclaracion y lleva una vacia a {@code null}, antes de validar el largo.
     *
     * @param teacherContext la aclaracion tal como llego
     */
    // PMD lee la reasignacion del parametro como inutil, pero en un constructor compacto es el valor que queda en el
    // campo; null es "sin aclaracion", como en ItemCategoryRequest.
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"})
    public ReanalyzeRequest {
        teacherContext = teacherContext == null || teacherContext.isBlank() ? null : teacherContext.strip();
    }

    /**
     * No expone la aclaracion: es texto del profesor para la IA y no va a un log.
     *
     * @return una representacion sin el texto
     */
    @Override
    public String toString() {
        return "ReanalyzeRequest[teacherContext=" + (teacherContext == null ? "ausente" : "omitido") + "]";
    }
}
