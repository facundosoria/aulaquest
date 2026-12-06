package com.utn.tpi.roadmap.common.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

import java.util.Map;

/**
 * Código genérico y params por defecto de los errores de framework, según el
 * estado HTTP (contrato común #214).
 */
public final class GenericErrorCodes {

    private GenericErrorCodes() {
    }

    /**
     * Código genérico compartido según el estado HTTP.
     * @param status estado HTTP
     * @return el código canónico
     */
    public static String code(HttpStatusCode status) {
        if (status.isSameCodeAs(HttpStatus.BAD_REQUEST)) {
            return RoadmapErrorCode.BAD_REQUEST.name();
        }
        if (status.isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
            return RoadmapErrorCode.UNAUTHENTICATED.name();
        }
        if (status.isSameCodeAs(HttpStatus.FORBIDDEN)) {
            return RoadmapErrorCode.FORBIDDEN.name();
        }
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return RoadmapErrorCode.ROUTE_NOT_FOUND.name();
        }
        if (status.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED)) {
            return RoadmapErrorCode.METHOD_NOT_ALLOWED.name();
        }
        if (status.isSameCodeAs(HttpStatus.NOT_ACCEPTABLE)) {
            return RoadmapErrorCode.NOT_ACCEPTABLE.name();
        }
        if (status.isSameCodeAs(HttpStatus.CONFLICT)) {
            return RoadmapErrorCode.CONFLICT.name();
        }
        if (status.isSameCodeAs(HttpStatus.PAYLOAD_TOO_LARGE)) {
            return RoadmapErrorCode.PAYLOAD_TOO_LARGE.name();
        }
        if (status.isSameCodeAs(HttpStatus.UNSUPPORTED_MEDIA_TYPE)) {
            return RoadmapErrorCode.UNSUPPORTED_MEDIA_TYPE.name();
        }
        if (status.isSameCodeAs(HttpStatus.UNPROCESSABLE_ENTITY)) {
            return RoadmapErrorCode.VALIDATION_ERROR.name();
        }
        if (status.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS)) {
            return RoadmapErrorCode.RATE_LIMITED.name();
        }
        if (status.isSameCodeAs(HttpStatus.BAD_GATEWAY)) {
            return RoadmapErrorCode.BAD_GATEWAY.name();
        }
        if (status.isSameCodeAs(HttpStatus.SERVICE_UNAVAILABLE)) {
            return RoadmapErrorCode.SERVICE_UNAVAILABLE.name();
        }
        if (status.isSameCodeAs(HttpStatus.GATEWAY_TIMEOUT)) {
            return RoadmapErrorCode.TIMEOUT.name();
        }
        return RoadmapErrorCode.INTERNAL_ERROR.name();
    }

    /**
     * Params por defecto: {@code method} en el 405, vacío en el resto.
     * @param status estado HTTP
     * @param request request en curso
     * @return mapa de parámetros
     */
    public static Map<String, Object> params(HttpStatusCode status, WebRequest request) {
        if (status.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED)
                && request instanceof ServletWebRequest servletRequest) {
            return Map.of("method", servletRequest.getRequest().getMethod());
        }
        return Map.of();
    }
}
