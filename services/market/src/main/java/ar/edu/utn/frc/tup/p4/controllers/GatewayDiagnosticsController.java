package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gateway integration diagnostics, consolidating the previous bare
 * {@code /ping} health check into the three-tier convention:
 * <ul>
 *     <li>{@code ${app.api.public-path}/ping} — no token (anti-spoofing check)</li>
 *     <li>{@code ${app.api.private-path}/whoami} — any authenticated caller</li>
 *     <li>{@code ${app.api.private-path}/internal} — only MS role with scope</li>
 * </ul>
 * HARD RULE: {@code ${app.api.*}} placeholders, NEVER literals {@code "/api/..."}.
 */
@RestController
public class GatewayDiagnosticsController {

    /**
     * Identifier used to name this service in diagnostic responses.
     */
    private static final String SERVICE_ID = "market-service";

    /**
     * Scope required to reach the internal-tier diagnostic endpoint.
     */
    private static final String INTERNAL_SCOPE = "market.catalog.read";

    /**
     * Public health check: reachable without any identity headers.
     *
     * @param req the current HTTP request
     * @return diagnostic payload with no principal
     */
    @Operation(summary = "Ping (Public)", responses = @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = "{\"service\": \"market-service\", "
                            + "\"path\": \"/api/market/ping\"}"))))
    @GetMapping("${app.api.public-path}/ping")
    public Map<String, Object> ping(HttpServletRequest req) {
        return respond(req, null);
    }

    /**
     * Echoes back the caller's identity as propagated by the gateway.
     *
     * @param req the current HTTP request
     * @param auth the authenticated principal
     * @return diagnostic payload including the resolved principal
     */
    @Operation(summary = "Who Am I", responses = @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = "{\"service\": \"market-service\", \"principal\": \"user-123\", "
                            + "\"authorities\": [\"STUDENT\"]}"))))
    @GetMapping("${app.api.private-path}/whoami")
    public Map<String, Object> whoami(HttpServletRequest req, Authentication auth) {
        return respond(req, auth);
    }

    /**
     * Internal, service-to-service only diagnostic endpoint, gated by the
     * {@code MS} role plus the {@value #INTERNAL_SCOPE} scope.
     *
     * @param req the current HTTP request
     * @param auth the authenticated principal
     * @return diagnostic payload including the resolved principal
     */
    @Operation(summary = "Internal Diagnostics", responses = @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = "{\"service\": \"market-service\", \"principal\": \"microservice\", "
                            + "\"authorities\": [\"MS\", \"market.catalog.read\"]}"))))
    @GetMapping("${app.api.private-path}/internal")
    @PreAuthorize("hasRole('MS') and hasAuthority('" + INTERNAL_SCOPE + "')")
    public Map<String, Object> internal(HttpServletRequest req, Authentication auth) {
        return respond(req, auth);
    }

    /**
     * Builds the shared diagnostic response body.
     *
     * @param req the current HTTP request
     * @param auth the authenticated principal, or {@code null} for anonymous callers
     * @return the diagnostic payload
     */
    private Map<String, Object> respond(HttpServletRequest req, Authentication auth) {
        Map<String, String> headers = new LinkedHashMap<>();
        List.of(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_ID,
                IdentityHeaders.USER_ROLES, IdentityHeaders.SERVICE_ID,
                IdentityHeaders.SERVICE_SCOPES, IdentityHeaders.REQUEST_ID)
                .forEach(h -> headers.put(h, req.getHeader(h)));
        headers.put("Authorization", req.getHeader("Authorization") == null
                ? null : "[present, not exposed]");

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("service", SERVICE_ID);
        r.put("path", req.getRequestURI());
        r.put("received_headers", headers);
        r.put("principal", auth == null ? null : auth.getName());
        r.put("authorities", auth == null ? List.of()
                : auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
        return r;
    }
}
