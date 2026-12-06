package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Issue #93 / etapa 2: adapta las reglas de servicio al contrato, separadas de Bean Validation y de HTTP. */
final class RuleErrors {

    /** La notacion tecnica de una regla; no acepta una frase libre. */
    private static final Pattern RULE = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z0-9_]+)+$");

    private RuleErrors() {
    }

    /**
     * Lee solo la notacion de regla de una anotacion, incluido el prefijo de campo legado de HU56.
     *
     * @param field el campo de la violacion
     * @param message el mensaje de la anotacion
     * @return la regla estable, o {@code null} si es texto libre
     */
    static String ruleOf(final String field, final String message) {
        if (message == null) {
            return null;
        }
        if (RULE.matcher(message).matches()) {
            return message;
        }
        final String prefix = field + ": ";
        if (message.startsWith(prefix)) {
            final String rule = message.substring(prefix.length());
            return RULE.matcher(rule).matches() ? rule : null;
        }
        return null;
    }

    /**
     * Conserva campo, regla y parametros de un rechazo que ya los conoce como datos.
     *
     * @param error el rechazo de servicio
     * @return sus campos invalidos, o una lista vacia si no identifica un campo
     */
    static List<FieldErrorApi> fieldsOf(final ResponseStatusException error) {
        if (!(error instanceof FieldRuleViolationException rejection)) {
            return List.of();
        }
        final Map<String, Object> params = new LinkedHashMap<>(rejection.details());
        params.put("rule", rejection.rule());
        return List.of(new FieldErrorApi(rejection.field(), ValidationErrors.codeOfRule(rejection.rule()), params));
    }

    /**
     * Adapta el limite multipart sin publicar un maximo desconocido ni el detalle del contenedor.
     *
     * @param error el rechazo del contenedor
     * @return el rechazo de archivo con su mensaje publico anterior
     */
    static FieldRuleViolationException fileTooLarge(final MaxUploadSizeExceededException error) {
        final Map<String, Object> params = error.getMaxUploadSize() > 0
                ? Map.of("maxBytes", error.getMaxUploadSize()) : Map.of();
        return new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ItemFileImportService.FILE_FIELD,
                "item_import.file.too_large", params, ItemFileImportService.FILE_FIELD + ": item_import.file.too_large", error);
    }
}
