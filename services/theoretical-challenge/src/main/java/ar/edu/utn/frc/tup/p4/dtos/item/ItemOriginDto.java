package ar.edu.utn.frc.tup.p4.dtos.item;

import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * HU84 - De que pregunta del generador de Tema 07 sale un item importado.
 *
 * <p>La clave es el pedido de generacion mas la posicion de la pregunta en el borrador, y no el id
 * de la pregunta: Tema 07 le asigna un id nuevo en cada version del borrador, mientras que la
 * posicion no cambia. Con esa clave, importar dos veces la misma pregunta devuelve el item que ya
 * estaba en lugar de crear otro.</p>
 *
 * <p>HU91 (D1) - La cohorte del pedido de generacion viaja con el origen: el Tema 07 busca el material
 * de la sugerencia de correccion por cohorte y pedido. Es opcional mientras el importador del front
 * (HU87) no la mande: sin cohorte la pregunta se importa igual y sus respuestas quedan sin sugerencia
 * ({@code NO_ORIGIN}). No forma parte de la clave de importacion: reimportar con la cohorte la completa
 * en el item que no la tenia.</p>
 *
 * <p>HU108 - {@code source} dice si el origen es del generador o de un archivo, cuyo "pedido" se calcula del
 * contenido de la pregunta. Solo sale en la respuesta: lo decide el servicio por el camino del alta, nunca el
 * cliente, asi que en el pedido se ignora.</p>
 *
 * @param generationRequestId el pedido de generacion de Tema 07
 * @param position            la posicion de la pregunta en el borrador, desde 1
 * @param courseCohortId      la cohorte del pedido de generacion, o {@code null} si el front no la mando
 * @param source              HU108: de donde vino el origen, o {@code null} en un pedido
 */
@Schema(description = "HU84: origen de un item importado del generador de preguntas de Tema 07. "
        + "Va completo o no va.")
public record ItemOriginDto(
        @Schema(description = "Id del pedido de generacion de Tema 07.")
        @NotNull(message = "item.origin.generation_request_id.required")
        @JsonProperty("generation_request_id")
        UUID generationRequestId,

        @Schema(description = "Posicion de la pregunta en el borrador, desde 1.", minimum = "1")
        @NotNull(message = "item.origin.position.required")
        @Min(value = 1, message = "item.origin.position.min")
        Integer position,

        @Schema(description = "HU91: cohorte del pedido de generacion de Tema 07. Opcional: sin ella la pregunta "
                + "se importa igual, pero sus respuestas no reciben sugerencia de correccion. Reimportar con la "
                + "cohorte la completa en el item que no la tenia.", nullable = true)
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,

        @Schema(description = "HU108: de donde vino el origen. GENERATOR: una pregunta del generador de Tema 07 "
                + "(HU84). FILE: una fila de un archivo importado (HU108); el pedido de generacion se calcula del "
                + "contenido y no existe en Tema 07. Solo en la respuesta: en el pedido se ignora.",
                accessMode = Schema.AccessMode.READ_ONLY)
        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        ItemOriginSource source) {

    /**
     * El origen como llega en un pedido: sin {@code source}, que lo decide el servicio.
     *
     * @param requestId     el pedido de generacion de Tema 07
     * @param draftPosition la posicion de la pregunta en el borrador, desde 1
     * @param cohortId      la cohorte del pedido de generacion, o {@code null}
     */
    public ItemOriginDto(final UUID requestId, final Integer draftPosition, final UUID cohortId) {
        this(requestId, draftPosition, cohortId, null);
    }
}
