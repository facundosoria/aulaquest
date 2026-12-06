package ar.edu.utn.frc.tup.p4.web;

import jakarta.servlet.http.HttpServletRequest;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Diagnostics of the Gateway integration. Exposes the two private
 * accesses of the convention:
 *   ${app.api.private-path}/whoami -> any authenticated caller
 *   ${app.api.private-path}/internal -> only MS role with scope (layer 1 + layer 2)
 * HARD RULE: ${app.api.*} placeholders, NEVER literal "/api/...".
 */
@RestController
public class GatewayDiagnosticsController {

    /**
     * Returns the identity and the headers propagated by the gateway.
     * @param request the incoming request
     * @param auth the authentication resolved by the identity filter
     * @return the detail of the caller
     */
    @GetMapping("${app.api.private-path}/whoami")
    public Map<String, Object> whoAmI(HttpServletRequest request, Authentication auth) {
        return buildResponse(request, auth);
    }

    /**
     * Internal micro-to-micro endpoint: requires MS role and scope.
     * @param request the incoming request
     * @param auth the authentication resolved by the identity filter
     * @return the detail of the caller
     */
    @GetMapping("${app.api.private-path}/internal")
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.ping.read')")
    public Map<String, Object> internal(HttpServletRequest request, Authentication auth) {
        return buildResponse(request, auth);
    }

    private Map<String, Object> buildResponse(HttpServletRequest request, Authentication auth) {
        Map<String, String> headers = new LinkedHashMap<>();
        List.of(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_ID,
                IdentityHeaders.USER_ROLES, IdentityHeaders.SERVICE_ID,
                IdentityHeaders.SERVICE_SCOPES, IdentityHeaders.REQUEST_ID)
                .forEach(h -> headers.put(h, request.getHeader(h)));
        headers.put("Authorization", request.getHeader("Authorization") == null
                ? null : "[present, not exposed]");

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", "practical-challenge-service");
        response.put("path", request.getRequestURI());
        response.put("received_headers", headers);
        response.put("principal", auth == null ? null : auth.getName());
        response.put("authorities", auth == null ? List.of()
                : auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
        return response;
    }
}
