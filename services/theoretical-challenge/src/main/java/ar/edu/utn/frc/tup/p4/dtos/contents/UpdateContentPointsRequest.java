package ar.edu.utn.frc.tup.p4.dtos.contents;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Los puntajes nuevos de un contenido ya compuesto (HU49).
 *
 * <p>Trae el puntaje de <em>todas</em> sus preguntas, no solo de las que cambian:
 * la suma de 100,00 se valida sobre lo que queda guardado, y con un pedido parcial
 * el servicio tendria que completar la cuenta con valores que el profesor no esta
 * viendo.</p>
 *
 * @param items el puntaje de cada pregunta del contenido
 */
@Schema(description = "El puntaje nuevo de cada pregunta del contenido. Tienen que venir todas y sumar 100,00")
public record UpdateContentPointsRequest(

        @NotEmpty(message = "faltan los puntajes de las preguntas")
        List<@NotNull(message = "hay una pregunta vacia") @Valid QuestionPointsRequest> items) {

    /**
     * La misma version dos veces haria que una de las dos se pierda al guardar.
     *
     * @return {@code true} si ninguna version se repite
     */
    @JsonIgnore
    @AssertTrue(message = "hay una pregunta incluida dos veces")
    public boolean isEachItemOnce() {
        // Lo que falte o sea nulo ya lo reportan las otras validaciones.
        if (items == null) {
            return true;
        }
        final List<Long> ids = items.stream()
                .filter(Objects::nonNull)
                .map(QuestionPointsRequest::itemVersionId)
                .filter(Objects::nonNull)
                .toList();
        return ids.stream().distinct().count() == ids.size();
    }
}
