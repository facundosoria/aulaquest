package ar.edu.utn.frc.tup.p4.dtos.common;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Error API DTO class.
 *
 * <p>HU30: es el cuerpo de todo error del servicio, tanto de {@code ApiExceptionHandler} como de los
 * 401 y 403 de {@code AccessDeniedResponse}. Las descripciones de {@code @Schema} son las que lee otro
 * grupo en el contrato publicado, por eso explican como interpretar {@code message}.</p>
 *
 * <p>Issue #93: tiene la forma de {@code application/problem+json} (RFC 9457) mas {@code code},
 * {@code params} y {@code errors}, el contrato comun de los 13 servicios. El cambio es aditivo: {@code error}
 * y {@code message} siguen con el mismo formato y contenido hasta que el front migre al {@code code}.</p>
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@JsonPropertyOrder({"type", "title", "status", "detail", "instance", "code", "params", "errors", "timestamp",
        "error", "message"})
@Schema(description = "Cuerpo comun de todos los errores del servicio (HU30, issue #93). Content-Type: "
        + "application/problem+json (RFC 9457)")
public class ErrorApi {

    /**
     * Problem type.
     */
    @Schema(description = "RFC 9457. Ya no identifica el error: para eso esta 'code'", example = "about:blank")
    private String type;

    /**
     * Problem title.
     */
    @Schema(description = "La frase del codigo HTTP", example = "Conflict")
    private String title;

    /**
     * Error code number.
     */
    @Schema(description = "El codigo HTTP, el mismo de la respuesta", example = "409")
    private Integer status;

    /**
     * Human readable detail.
     */
    @Schema(description = "Texto de compatibilidad y depuracion, el mismo de 'message'. La interfaz elige "
            + "su texto por 'code' o por las reglas estructuradas de 'errors'; no muestra detalles desconocidos.",
            example = "student_ids: anonymization.retention_not_met; blocked: 2")
    private String detail;

    /**
     * Request path.
     */
    @Schema(description = "La ruta del pedido que fallo", example = "/api/theoretical-challenge/anonymization")
    private String instance;

    /**
     * Stable error code.
     */
    @Schema(description = "Identificador estable en SCREAMING_SNAKE_CASE. Se combina con las reglas de 'errors' "
            + "cuando el rechazo identifica campos. Un codigo nunca se renombra ni se reutiliza.",
            example = "THEORY_ANONYMIZATION_RETENTION_NOT_MET")
    private String code;

    /**
     * Variable data of the message.
     */
    @Schema(description = "Datos variables del error, con nombre en camelCase. {} si no hay.",
            example = "{\"blocked\": 2, \"openAttempts\": 1}")
    private Map<String, Object> params;

    /**
     * One entry per invalid field.
     */
    @Schema(description = "Una entrada por violacion de campo, incluidas las reglas de servicio. Puede haber varias "
            + "para un mismo campo. [] cuando el rechazo no identifica campos.")
    private List<FieldErrorApi> errors;

    /**
     * Timestamp when the error occurred.
     */
    @Schema(description = "Cuando ocurrio el error, ISO-8601 en UTC", example = "2026-10-07T12:00:00Z")
    private String timestamp;

    /**
     * Error Code name.
     */
    @Schema(description = "La frase del codigo HTTP (campo anterior al contrato comun; se mantiene "
            + "durante la migracion)", example = "Conflict")
    private String error;

    /**
     * Error Code description.
     */
    @Schema(description = "Que fallo. En los errores de validacion y de reglas tiene la forma "
            + "'campo: codigo; dato: valor', con el campo como viaja en el wire (snake_case). Si hay "
            + "varios problemas de validacion, van separados por '; ' y en orden alfabetico. Se mantiene "
            + "igual durante la migracion al 'code'; el texto libre de los demas mensajes es para "
            + "una persona y puede cambiar.",
            example = "student_ids: anonymization.retention_not_met; blocked: 2")
    private String message;
}
