package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * llm 4.109.0 - Los terminos clave que el profesor deja al corregir una pregunta abierta. Reemplazan a los que el
 * Tema 07 elige solo, para todas las entregas de esa pregunta en el cuestionario. Una lista vacia vuelve a los del
 * Tema 07.
 *
 * @param keyTerms los terminos, en el orden en que se muestran
 */
@Schema(description = "Terminos clave del profesor para una pregunta abierta del cuestionario")
public record UpdateKeyTermsRequest(

        @ArraySchema(arraySchema = @Schema(description = "Los terminos que cuentan, con sus sinonimos. Vacia vuelve a "
                + "los que elige el Tema 07"), maxItems = UpdateKeyTermsRequest.MAX_TERMS)
        @NotNull(message = "correction.key_terms.required")
        @Size(max = UpdateKeyTermsRequest.MAX_TERMS, message = "correction.key_terms.too_many")
        @JsonProperty("key_terms")
        List<@NotNull(message = "correction.key_terms.term.required") @Valid KeyTermDto> keyTerms) {

    /** Los terminos que acepta una pregunta (contrato del Tema 07). */
    public static final int MAX_TERMS = 50;
}
