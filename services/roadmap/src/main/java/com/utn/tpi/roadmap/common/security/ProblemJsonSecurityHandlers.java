package com.utn.tpi.roadmap.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.RoadmapErrorCode;
import com.utn.tpi.roadmap.common.web.TraceId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 401 y 403 del filtro de seguridad como {@code problem+json} (RFC 9457, #214):
 * el 401 no queda con el body vacío y el 403 de las reglas de URL trae
 * {@code code}. Escribe un cuerpo plano (no el mapa {@code properties} del
 * {@link org.springframework.http.ProblemDetail}).
 */
@RequiredArgsConstructor
public final class ProblemJsonSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Serializa el cuerpo de error en la respuesta. */
    private final ObjectMapper objectMapper;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        write(response, request, HttpStatus.UNAUTHORIZED, RoadmapErrorCode.UNAUTHENTICATED.name());
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        write(response, request, HttpStatus.FORBIDDEN, RoadmapErrorCode.FORBIDDEN.name());
    }

    private void write(HttpServletResponse response, HttpServletRequest request, HttpStatus status, String code)
            throws IOException {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", status.getReasonPhrase());
        problem.put("status", status.value());
        problem.put("code", code);
        problem.put("params", Map.of());
        problem.put("errors", List.of());
        problem.put("timestamp", Instant.now().toString());
        String traceId = TraceId.from(request.getHeader("traceparent"), request.getHeader("X-Request-Id"));
        if (traceId != null) {
            problem.put("trace_id", traceId);
        }
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
