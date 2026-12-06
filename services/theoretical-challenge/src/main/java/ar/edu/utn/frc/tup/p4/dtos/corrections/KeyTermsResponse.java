package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * llm 4.109.0 - Los terminos clave del profesor de una pregunta abierta del cuestionario.
 *
 * @param contentItemId la pregunta dentro del cuestionario
 * @param keyTerms      los terminos; vacia si el Tema 07 los elige solo
 * @param revision      cuantas veces cambiaron los terminos o los contenidos del cuestionario
 * @param requested     cuantas respuestas pendientes de la pregunta vuelven a pedir la sugerencia
 */
@Schema(description = "Terminos clave del profesor de una pregunta abierta del cuestionario")
public record KeyTermsResponse(
        @Schema(description = "La pregunta dentro del cuestionario")
        @JsonProperty("content_item_id") Long contentItemId,
        @Schema(description = "Los terminos; vacia si los elige el Tema 07")
        @JsonProperty("key_terms") List<KeyTermDto> keyTerms,
        @Schema(description = "Cuantas veces cambiaron los terminos o los contenidos del cuestionario")
        int revision,
        @Schema(description = "Cuantas respuestas pendientes de la pregunta vuelven a pedir la sugerencia; 0 al leer")
        int requested) {
}
