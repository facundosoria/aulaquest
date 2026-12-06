package com.utn.tpi.roadmap.common.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzErrorResponder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Returns authorization errors in Roadmap's Problem Details shape. */
public final class RoadmapAuthzErrorResponder implements AuthzErrorResponder {

    /** Absolute base URI of the platform's typed errors. */
    private static final String ERROR_TYPE_BASE = "https://tpi.utn.frc/errors/";

    /** Creates the Roadmap authorization error writer. */
    @SuppressWarnings({"PMD.UnnecessaryConstructor", "PMD.UncommentedEmptyConstructor"})
    public RoadmapAuthzErrorResponder() {
        // The project PMD profile requires explicit constructors.
    }

    @Override
    public ResponseEntity<?> notFound() {
        return response(HttpStatus.NOT_FOUND, RoadmapErrorCode.ROUTE_NOT_FOUND.name());
    }

    @Override
    public ResponseEntity<?> denied() {
        return response(HttpStatus.FORBIDDEN, RoadmapErrorCode.FORBIDDEN.name());
    }

    /**
     * Returns the controlled 503 when the permission source is unavailable.
     * @return Problem Details response
     */
    public ResponseEntity<?> unavailable() {
        return response(HttpStatus.SERVICE_UNAVAILABLE, RoadmapErrorCode.AUTHZ_UNAVAILABLE.name());
    }

    /**
     * A service sent no usable organization on a tenant route.
     * @return 403 problem with type {@code organization-required}
     */
    public ResponseEntity<?> organizationRequired() {
        return response(HttpStatus.FORBIDDEN, RoadmapErrorCode.FORBIDDEN.name(), ERROR_TYPE_BASE + "organization-required");
    }

    /**
     * The {@code organization_id} query differs from the organization header.
     * @return 403 problem with type {@code organization-mismatch}
     */
    public ResponseEntity<?> organizationMismatch() {
        return response(HttpStatus.FORBIDDEN, RoadmapErrorCode.FORBIDDEN.name(), ERROR_TYPE_BASE + "organization-mismatch");
    }

    /**
     * The {@code organization_id} query is not a UUID.
     * @return 400 problem with type {@code invalid-organization-id}
     */
    public ResponseEntity<?> organizationMalformed() {
        return response(HttpStatus.BAD_REQUEST, RoadmapErrorCode.VALIDATION_ERROR.name(),
                ERROR_TYPE_BASE + "invalid-organization-id");
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, String code) {
        return response(status, code, "about:blank");
    }

    private ResponseEntity<Map<String, Object>> response(HttpStatus status, String code, String type) {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", type);
        problem.put("title", status.getReasonPhrase());
        problem.put("status", status.value());
        problem.put("code", code);
        problem.put("params", Map.of());
        problem.put("errors", List.of());
        problem.put("timestamp", Instant.now().toString());
        String traceId = traceId();
        if (traceId != null) {
            problem.put("trace_id", traceId);
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private static String traceId() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        HttpServletRequest request = attributes.getRequest();
        return TraceId.from(request.getHeader("traceparent"), request.getHeader("X-Request-Id"));
    }
}
