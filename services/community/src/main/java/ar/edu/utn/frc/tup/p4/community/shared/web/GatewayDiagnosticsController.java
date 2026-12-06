package ar.edu.utn.frc.tup.p4.community.shared.web;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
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
 * Gateway diagnostics used by the round-trip check. The public ping lives in
 * PingController. Paths use {@code ${app.api.*}} placeholders, never literals.
 */
@RestController
public class GatewayDiagnosticsController {

    /**
     * Echoes what the gateway propagated; any authenticated caller.
     * @param req current request
     * @param auth authenticated caller
     * @return received identity headers, principal and authorities
     */
    @GetMapping("${app.api.private-path}/whoami")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> whoami(final HttpServletRequest req, final Authentication auth) {
        return respond(req, auth);
    }

    /**
     * Same echo, only for service principals (ROLE_MS). The micro offers no
     * scopes, so there is no catalog scope to require: the audience check is
     * done by the gateway and the MS role keeps people out.
     * @param req current request
     * @param auth authenticated caller
     * @return received identity headers, principal and authorities
     */
    @GetMapping("${app.api.private-path}/internal")
    @PreAuthorize("hasRole('MS')")
    public Map<String, Object> internal(final HttpServletRequest req, final Authentication auth) {
        return respond(req, auth);
    }

    private Map<String, Object> respond(final HttpServletRequest req, final Authentication auth) {
        final Map<String, String> headers = new LinkedHashMap<>();
        List.of(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_ID,
                IdentityHeaders.USER_ROLES, IdentityHeaders.SERVICE_ID,
                IdentityHeaders.SERVICE_SCOPES, IdentityHeaders.REQUEST_ID)
                .forEach(h -> headers.put(h, req.getHeader(h)));
        headers.put("Authorization", req.getHeader("Authorization") == null
                ? null : "[present, not exposed]");

        final Map<String, Object> r = new LinkedHashMap<>();
        r.put("service", "community-service");
        r.put("path", req.getRequestURI());
        r.put("receivedHeaders", headers);
        r.put("principal", auth.getName());
        r.put("authorities", auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).sorted().toList());
        return r;
    }
}
