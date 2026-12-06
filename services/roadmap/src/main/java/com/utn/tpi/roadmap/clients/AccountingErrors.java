package com.utn.tpi.roadmap.clients;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Set;

/**
 * Lectura del cuerpo de error de Accounting (su {@code ErrorApi}: {@code error},
 * {@code message}, {@code path} y {@code request_id}). Un 404 solo
 * marca cuenta ausente cuando el código viaja en {@code error} o, como
 * tolerancia, en {@code code}; un 404 de otro origen (ruta mal ruteada, error
 * del Gateway) no debe confundirse con un faltante de datos.
 */
public final class AccountingErrors {

    /** Código de error que Accounting usa para una cuenta inexistente. */
    public static final String ACCOUNT_NOT_FOUND = "ACCOUNT_NOT_FOUND";

    /** Texto que se registra cuando Accounting no informa un dato del cuerpo. */
    public static final String NOT_REPORTED = "no informado";

    /** Máximo de caracteres del cuerpo que se escribe en el log. */
    public static final int MAX_LOGGED_BODY = 200;

    /** 4xx transitorios (408, 429): reintentar más tarde sí puede resolverlos. */
    private static final Set<Integer> TRANSIENT_CLIENT_ERRORS = Set.of(
            HttpStatus.REQUEST_TIMEOUT.value(), HttpStatus.TOO_MANY_REQUESTS.value());

    /** Lector del cuerpo de error de Accounting; no participa del mapeo exitoso. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AccountingErrors() {
    }

    /**
     * Indica si el cuerpo de un 404 marca cuenta ausente.
     * @param body cuerpo crudo del 404, posiblemente nulo o no JSON
     * @return true si {@code error} o {@code code} es {@code ACCOUNT_NOT_FOUND}
     */
    public static boolean isAccountNotFound(String body) {
        JsonNode node = parse(body);
        return ACCOUNT_NOT_FOUND.equals(codeOf(node, "error"))
                || ACCOUNT_NOT_FOUND.equals(codeOf(node, "code"));
    }

    /**
     * Indica si un 4xx es transitorio y sigue siendo indisponibilidad.
     * @param status estado HTTP con el que respondió Accounting
     * @return true si es 408 o 429
     */
    public static boolean isTransient(HttpStatusCode status) {
        return TRANSIENT_CLIENT_ERRORS.contains(status.value());
    }

    /**
     * Indica si el rechazo es de credenciales o permisos de la llamada de servicio.
     * @param status estado HTTP con el que respondió Accounting
     * @return true si es 401 o 403
     */
    public static boolean isAccessRejection(HttpStatusCode status) {
        return status.value() == HttpStatus.UNAUTHORIZED.value()
                || status.value() == HttpStatus.FORBIDDEN.value();
    }

    /**
     * Código estable del error ({@code error} o, como tolerancia, {@code code}).
     * @param body cuerpo crudo del error, posiblemente nulo o no JSON
     * @return código informado por Accounting, o {@code null} si no viene
     */
    public static String errorCode(String body) {
        JsonNode node = parse(body);
        String error = codeOf(node, "error");
        return error == null ? codeOf(node, "code") : error;
    }

    /**
     * {@code request_id} del error: es el {@code X-Request-Id} con el que
     * Accounting registra el caso en sus logs.
     * @param body cuerpo crudo del error, posiblemente nulo o no JSON
     * @return identificador informado por Accounting, o {@code null} si no viene
     */
    public static String requestId(String body) {
        return codeOf(parse(body), "request_id");
    }

    /**
     * Dato del cuerpo de error listo para el log: nunca {@code null}.
     * @param value dato leído del cuerpo, posiblemente nulo o vacío
     * @return el dato, o {@link #NOT_REPORTED} si Accounting no lo informó
     */
    public static String reported(String value) {
        return value == null || value.isBlank() ? NOT_REPORTED : value;
    }

    /**
     * Recorta el cuerpo que se escribe en el log para no volcar una página entera.
     * @param body cuerpo crudo, posiblemente nulo
     * @return cuerpo acotado
     */
    public static String truncate(String body) {
        if (body == null) {
            return "";
        }
        return body.length() <= MAX_LOGGED_BODY ? body : body.substring(0, MAX_LOGGED_BODY) + "...";
    }

    /**
     * Lee el cuerpo de error como JSON sin fallar por un cuerpo ajeno al contrato.
     * @param body cuerpo crudo, posiblemente nulo o no JSON
     * @return objeto JSON, o {@code null} si no hay cuerpo o no es JSON
     */
    private static JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readTree(body);
        } catch (JsonProcessingException exception) {
            return null;
        }
    }

    /**
     * Valor de texto de un campo del cuerpo de error.
     * @param node objeto JSON, posiblemente nulo
     * @param field nombre del campo
     * @return texto del campo, o {@code null} si no está
     */
    private static String codeOf(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
