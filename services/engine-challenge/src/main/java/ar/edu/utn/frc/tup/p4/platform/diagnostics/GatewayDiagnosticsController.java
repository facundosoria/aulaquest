package ar.edu.utn.frc.tup.p4.platform.diagnostics;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Diagnostic endpoints for verifying Gateway identity propagation
 * and service tokens.
 */
@RestController
@Tag(name = "Diagnostics", description = "Endpoints for Gateway integration diagnostics")
public class GatewayDiagnosticsController {

    /** Service discovery identifier. */
    private static final String SERVICE_ID = "engine-challenge-service";

    /**
     * Private route for any authenticated caller (person or service).
     *
     * @param req incoming HTTP request
     * @param auth resolved Spring Security authentication
     * @return diagnostic payload with received identity
     */
    @GetMapping("${app.api.private-path}/whoami")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Diagnostic whoami endpoint for authenticated principals")
    public Map<String, Object> whoami(HttpServletRequest req, Authentication auth) {
        return respond(req, auth);
    }

    /**
     * Internal micro-to-micro route guarded by MS role and specific service scope.
     *
     * @param req incoming HTTP request
     * @param auth resolved Spring Security authentication
     * @return diagnostic payload with received identity
     */
    @GetMapping("${app.api.private-path}/internal")
    @RequirePermission(value = "engine-challenge.ping.read", serviceScopes = {"engine-challenge.ping.read"})
    @PreAuthorize("hasRole('MS') and hasAuthority('engine-challenge.ping.read')")
    @Operation(summary = "Internal diagnostic endpoint for micro-to-micro calls")
    public Map<String, Object> internal(HttpServletRequest req, Authentication auth) {
        return respond(req, auth);
    }

    private Map<String, Object> respond(HttpServletRequest req, Authentication auth) {
        Map<String, String> headers = new LinkedHashMap<>();
        List.of(
                IdentityHeaders.PRINCIPAL_TYPE,
                IdentityHeaders.USER_ID,
                IdentityHeaders.USER_ROLES,
                IdentityHeaders.SERVICE_ID,
                IdentityHeaders.SERVICE_SCOPES,
                IdentityHeaders.REQUEST_ID
        ).forEach(h -> headers.put(h, req.getHeader(h)));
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
