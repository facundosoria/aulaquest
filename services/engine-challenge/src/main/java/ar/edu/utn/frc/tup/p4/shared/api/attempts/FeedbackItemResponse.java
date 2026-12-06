package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

/**
 * One technical feedback item of a practical correction (#316).
 *
 * @param source where the item comes from (CASE, COMPILE, STATIC, ...)
 * @param category item category
 * @param severity ERROR, WARNING or INFO
 * @param dimension evaluation dimension
 * @param file file it points at, or null
 * @param method method it points at, or null
 * @param line line it points at, or null
 * @param column column it points at, or null
 * @param message text in the requested language when Tema 05 has it
 * @param code stable code to translate, or null
 * @param params variable data of the code, or null
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Hallazgo tecnico de una correccion practica (#316)")
public record FeedbackItemResponse(
        @Schema(description = "Origen: CASE, COMPILE, STATIC, ...")
        String source,
        @Schema(description = "Categoria del hallazgo")
        String category,
        @Schema(description = "ERROR, WARNING o INFO")
        String severity,
        @Schema(description = "Dimension evaluada")
        String dimension,
        @Schema(description = "Archivo al que apunta")
        String file,
        @Schema(description = "Metodo al que apunta")
        String method,
        @Schema(description = "Linea a la que apunta")
        Integer line,
        @Schema(description = "Columna a la que apunta")
        Integer column,
        @Schema(description = "Texto en el idioma pedido cuando Practicos lo tiene")
        String message,
        @Schema(description = "Codigo estable para traducir; null si el hallazgo no tiene uno")
        String code,
        @Schema(description = "Datos variables del codigo")
        Map<String, Object> params) {
}
