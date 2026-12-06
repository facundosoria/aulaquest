package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatusCode;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * HU108 (#11430) - Un rechazo de una regla sobre un campo, con el campo, la regla y sus datos como datos.
 *
 * <p>El {@code message} tiene la forma de siempre ({@code campo: regla; dato: valor}), asi que para el cliente es un
 * rechazo como cualquier otro. Adentro del servicio, quien la atrapa lee el campo y la regla como datos: la importacion
 * de un archivo informa asi el rechazo del alta en la fila, con la columna y la regla, sin depender del texto.</p>
 */
public class FieldRuleViolationException extends ResponseStatusException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** El campo, como lo nombra el validador del alta ({@code origin.course_cohort_id}). */
    private final String rejectedField;

    /** El codigo punteado de la regla ({@code item.origin.course_mismatch}). */
    private final String rejectedRule;

    /** Los datos de la regla, en el orden en que van en el mensaje. */
    private final transient Map<String, Object> ruleData;

    /**
     * Crea el rechazo.
     *
     * @param status    el status de la respuesta
     * @param fieldName el campo
     * @param ruleCode  la regla
     * @param data      los datos de la regla, o vacio
     */
    public FieldRuleViolationException(final HttpStatusCode status, final String fieldName, final String ruleCode,
                                       final Map<String, Object> data) {
        this(status, fieldName, ruleCode, data, messageOf(fieldName, ruleCode, data), null);
    }

    /**
     * Agrega datos estructurados sin cambiar el mensaje que todavia leen los clientes anteriores (issue #93).
     *
     * @param status        el status que ya tenia el rechazo
     * @param fieldName     el campo como viaja en el wire
     * @param ruleCode      la regla estable
     * @param data          los limites o parametros de la regla
     * @param legacyMessage el mensaje publico anterior, que no se usa para clasificar
     * @param cause         la causa original, o {@code null}
     */
    public FieldRuleViolationException(final HttpStatusCode status, final String fieldName, final String ruleCode,
                                       final Map<String, Object> data, final String legacyMessage, final Throwable cause) {
        super(status, legacyMessage, cause);
        this.rejectedField = fieldName;
        this.rejectedRule = ruleCode;
        this.ruleData = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    /**
     * Crea el rechazo sin datos.
     *
     * @param status    el status de la respuesta
     * @param fieldName el campo
     * @param ruleCode  la regla
     */
    public FieldRuleViolationException(final HttpStatusCode status, final String fieldName, final String ruleCode) {
        this(status, fieldName, ruleCode, Map.of());
    }

    /**
     * El {@code message} de un rechazo, con la forma que usa todo el servicio.
     *
     * @param fieldName el campo
     * @param ruleCode  la regla
     * @param data      los datos de la regla, o vacio
     * @return {@code campo: regla; dato: valor}
     */
    public static String messageOf(final String fieldName, final String ruleCode, final Map<String, Object> data) {
        return fieldName + ": " + ruleCode + data.entrySet().stream()
                .map(entry -> "; " + entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining());
    }

    /**
     * El campo rechazado.
     *
     * @return el campo, como lo nombra el validador del alta
     */
    public String field() {
        return rejectedField;
    }

    /**
     * La regla que no se cumplio.
     *
     * @return el codigo punteado de la regla
     */
    public String rule() {
        return rejectedRule;
    }

    /**
     * Los datos de la regla.
     *
     * @return los datos, sin modificar
     */
    public Map<String, Object> details() {
        return ruleData;
    }
}
