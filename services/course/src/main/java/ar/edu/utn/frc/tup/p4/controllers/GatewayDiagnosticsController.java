package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.jobs.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Diagnostico de la integracion con el API Gateway, no endpoints de negocio:
 * ping sin token (anti-spoofing), whoami con identidad de persona, internal
 * solo para otro micro con scope, jwks-status como canario de la firma.
 * Las rutas salen de app.api.*, nunca de un literal.
 */
@RestController
@Tag(name = "Gateway diagnostics",
        description = "Verificacion de la integracion con el API Gateway")
public class GatewayDiagnosticsController {

    /** Nombre del servicio, para identificar la respuesta. */
    private static final String SERVICE_ID = "course-service";

    /** Canario de la cadena de firma. */
    private final JwksRefreshJob jwksRefreshJob;

    /** Cliente micro-a-micro hacia users-service. */
    private final UsersProfileClient usersProfileClient;

    /**
     * Crea el controller.
     *
     * @param jwksJob job que lee el JWKS
     * @param profileClient cliente hacia users-service
     */
    public GatewayDiagnosticsController(JwksRefreshJob jwksJob,
                                        UsersProfileClient profileClient) {
        this.jwksRefreshJob = jwksJob;
        this.usersProfileClient = profileClient;
    }

    /**
     * Checks the service-token round trip to Users through the gateway.
     * Failures are returned in the body for diagnostics.
     * <p>Only ADMIN may call this; its token can read any profile.
     * @param userId identificador de la persona a consultar
     * @return resultado de cada tramo del recorrido
     */
    @GetMapping("${app.api.private-path}/users-profile/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Round trip micro-a-micro contra users-service")
    public Map<String, Object> usersProfile(@PathVariable String userId) {
        UUID organizationId = OrganizationScope.requireCurrent();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", SERVICE_ID);
        try {
            response.put("profile", usersProfileClient.fetchProfile(userId, organizationId));
            response.put("result", "ok");
        } catch (RuntimeException exception) {
            // Return only the type; the message may expose Users internals.
            response.put("result", "failed: " + exception.getClass().getSimpleName());
        }
        return response;
    }

    /**
     * Ruta publica: responde sin token. Si la respuesta muestra un rol que el
     * llamador mando a mano, el micro esta expuesto sin pasar por el gateway.
     *
     * @param request request entrante
     * @return cabeceras recibidas, sin identidad
     */
    @GetMapping("${app.api.public-path}/ping")
    @Operation(summary = "Ping publico, sin token")
    public Map<String, Object> ping(HttpServletRequest request) {
        return describe(request, null);
    }

    /**
     * Muestra la identidad que el gateway propago.
     *
     * @param request request entrante
     * @param authentication identidad construida desde las cabeceras
     * @return identidad y autoridades
     */
    @GetMapping("${app.api.private-path}/whoami")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Identidad propagada por el gateway")
    public Map<String, Object> whoami(HttpServletRequest request,
                                      Authentication authentication) {
        return describe(request, authentication);
    }

    /**
     * Solo alcanzable por otro microservicio con el scope del catalogo.
     *
     * @param request request entrante
     * @param authentication identidad del servicio llamador
     * @return identidad y autoridades
     */
    @GetMapping("${app.api.private-path}/internal")
    @PreAuthorize("hasRole('MS') and hasAuthority('course.enrollment.read')")
    @RequirePermission(value = "course.enrollments.read", serviceScopes = "course.enrollment.read")
    @Operation(summary = "Solo microservicios con el scope course.enrollment.read")
    public Map<String, Object> internal(HttpServletRequest request,
                                        Authentication authentication) {
        OrganizationScope.requireCurrent();
        return describe(request, authentication);
    }

    /**
     * Estado del job de JWKS. Es observabilidad propia, no un endpoint de negocio.
     *
     * @return resultado, cantidad de claves y kids vistos
     */
    @GetMapping("${app.api.private-path}/jwks-status")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Estado del canario de la cadena de firma")
    public Map<String, Object> jwksStatus() {
        JwksRefreshJob.Status status = jwksRefreshJob.currentStatus();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", SERVICE_ID);
        response.put("result", status.result());
        response.put("keys", status.keyCount());
        response.put("kids", status.kids());
        response.put("updatedAt", status.updatedAt());
        return response;
    }

    private Map<String, Object> describe(HttpServletRequest request,
                                         Authentication authentication) {
        Map<String, String> headers = new LinkedHashMap<>();
        List.of(IdentityHeaders.PRINCIPAL_TYPE,
                        IdentityHeaders.USER_ID,
                        IdentityHeaders.USER_ROLES,
                        IdentityHeaders.SERVICE_ID,
                        IdentityHeaders.SERVICE_SCOPES,
                        IdentityHeaders.REQUEST_ID)
                .forEach(header -> headers.put(header, request.getHeader(header)));
        // Nunca se expone el token, solo si vino o no.
        headers.put("Authorization",
                request.getHeader("Authorization") == null ? null : "[presente, no expuesto]");

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", SERVICE_ID);
        response.put("path", request.getRequestURI());
        response.put("receivedHeaders", headers);
        response.put("principal", authentication == null ? null : authentication.getName());
        response.put("authorities", authentication == null
                ? List.of()
                : authentication.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .sorted()
                        .toList());
        return response;
    }
}
