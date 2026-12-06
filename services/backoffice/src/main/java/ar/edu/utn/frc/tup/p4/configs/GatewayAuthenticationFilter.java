package ar.edu.utn.frc.tup.p4.configs;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Filtro de borde del Backoffice (US-03 T1).
 * Traduce los headers de confianza que inyecta el Gateway de T01 en una
 * autenticacion local. Nunca valida firmas ni expiracion de JWT: esa es
 * potestad exclusiva del Gateway.
 */
public final class GatewayAuthenticationFilter extends OncePerRequestFilter {

    /** Header con el tipo de actor propagado por el Gateway. */
    public static final String HEADER_PRINCIPAL_TYPE = "X-Principal-Type";

    /** Header con el identificador del usuario autenticado. */
    public static final String HEADER_USER_ID = "X-User-Id";

    /** Header con los roles confirmados, separados por comas. */
    public static final String HEADER_USER_ROLES = "X-User-Roles";

    /** Header con el identificador del microservicio llamador. */
    public static final String HEADER_SERVICE_ID = "X-Service-Id";

    /** Header con los scopes del microservicio, separados por comas. */
    public static final String HEADER_SERVICE_SCOPES = "X-Service-Scopes";

    /** Header de correlacion de la peticion. */
    public static final String HEADER_REQUEST_ID = "X-Request-Id";

    /** Header de trazabilidad distribuida W3C. */
    public static final String HEADER_TRACEPARENT = "traceparent";

    /** Clave de MDC para correlacionar los logs de una peticion. */
    public static final String MDC_REQUEST_ID = "requestId";

    /** Clave de MDC para la traza distribuida W3C. */
    public static final String MDC_TRACEPARENT = HEADER_TRACEPARENT;

    /** Valor de tipo de actor para una persona. */
    private static final String PRINCIPAL_TYPE_USER = "user";

    /** Valor de tipo de actor para un microservicio. */
    private static final String PRINCIPAL_TYPE_SERVICE = "service";

    /** Prefijo que Spring Security exige para los roles. */
    private static final String ROLE_PREFIX = "ROLE_";

    /** Prefijo de autoridad para los scopes de microservicio. */
    private static final String SCOPE_PREFIX = "SCOPE_";

    /**
     * Service role of the API Gateway contract v3: it travels inside
     * X-Service-Scopes ("roles first, then scopes") and is never assumed.
     */
    private static final String ROLE_SERVICE = "MS";

    /** Separador de roles y de scopes dentro de un header. */
    private static final String VALUE_SEPARATOR = ",";

    /** Person roles defined by the API Gateway contract v3 of T01. */
    private static final Set<String> ALLOWED_USER_ROLES =
            Set.of("ADMIN", "GESTOR", "PROFESSOR", "STUDENT");

    /**
     * Shape of X-Request-Id accepted by the API Gateway contract v3. Any other
     * value is kept out of the MDC, so it never reaches logs, the outbox rows
     * or the calls to other services.
     */
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /**
     * Legacy service scopes, matched upper-cased and granted with the SCOPE_
     * prefix. Kept while callers migrate to the platform scopes.
     */
    private static final Set<String> ALLOWED_SERVICE_SCOPES =
            Set.of("READ_PARAMS");

    /**
     * Platform service scopes. The header contract of T01 sends them as bare
     * authorities, so they are matched and granted verbatim (case-sensitive,
     * no SCOPE_ prefix).
     */
    private static final Set<String> ALLOWED_BARE_SERVICE_SCOPES =
            Set.of("backoffice.parameters.read", "backoffice.git.organization-repository.read");

    /** Logger del filtro de borde. */
    private static final Logger LOG =
            LoggerFactory.getLogger(GatewayAuthenticationFilter.class);

    /** Parametros de verificacion de origen del Gateway. */
    private final GatewayTrustProperties gatewayTrustProperties;

    /**
     * Crea el filtro y advierte si no hay verificacion de origen.
     * @param trustProperties parametros de confianza hacia el Gateway
     */
    public GatewayAuthenticationFilter(GatewayTrustProperties trustProperties) {
        this.gatewayTrustProperties = trustProperties;
        if (!StringUtils.hasText(trustProperties.getSharedSecret())) {
            LOG.warn("Sin secreto compartido configurado: la unica frontera de "
                    + "confianza hacia el Gateway es el aislamiento de red");
        }
    }

    /**
     * Puebla el SecurityContext a partir de los headers del Gateway.
     * @param request peticion HTTP entrante
     * @param response respuesta HTTP saliente
     * @param filterChain cadena de filtros a continuar
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        populateCorrelation(request);
        try {
            if (comesFromGateway(request)) {
                authenticate(request);
            } else {
                LOG.warn("Identidad descartada: la peticion no acredita origen "
                        + "en el Gateway de plataforma");
            }
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_REQUEST_ID);
            MDC.remove(MDC_TRACEPARENT);
        }
    }

    /**
     * Copies the correlation identifiers to the logging MDC. An X-Request-Id
     * outside the contract format is discarded without echoing its value, and
     * the request goes on.
     * @param request peticion HTTP entrante
     */
    private void populateCorrelation(HttpServletRequest request) {
        String requestId = header(request, HEADER_REQUEST_ID);
        if (StringUtils.hasText(requestId)) {
            if (REQUEST_ID_PATTERN.matcher(requestId).matches()) {
                MDC.put(MDC_REQUEST_ID, requestId);
            } else {
                LOG.warn("X-Request-Id con formato invalido descartado en el borde");
            }
        }
        String traceparent = header(request, HEADER_TRACEPARENT);
        if (StringUtils.hasText(traceparent)) {
            MDC.put(MDC_TRACEPARENT, traceparent);
        }
    }

    /**
     * Comprueba que la peticion provenga del Gateway de plataforma.
     * Sin secreto configurado la confianza recae en el aislamiento de red,
     * de modo que no se rechaza nada.
     * @param request peticion HTTP entrante
     * @return true si el origen es aceptable para confiar en los headers
     */
    private boolean comesFromGateway(HttpServletRequest request) {
        String expected = gatewayTrustProperties.getSharedSecret();
        if (!StringUtils.hasText(expected)) {
            return true;
        }
        String received = header(request, gatewayTrustProperties.getHeaderName());
        return StringUtils.hasText(received)
                && MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        received.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Deriva la identidad local segun el tipo de actor recibido.
     * @param request peticion HTTP entrante
     */
    private void authenticate(HttpServletRequest request) {
        String principalType = header(request, HEADER_PRINCIPAL_TYPE);
        if (!StringUtils.hasText(principalType)) {
            return;
        }
        String normalized = principalType.toLowerCase(Locale.ROOT);
        if (PRINCIPAL_TYPE_USER.equals(normalized)) {
            authenticateUser(request);
        } else if (PRINCIPAL_TYPE_SERVICE.equals(normalized)) {
            authenticateService(request);
        } else {
            LOG.warn("Tipo de actor desconocido en el borde de seguridad");
        }
    }

    /**
     * Autentica a una persona a partir de su identificador y roles.
     * @param request peticion HTTP entrante
     */
    private void authenticateUser(HttpServletRequest request) {
        String userId = header(request, HEADER_USER_ID);
        List<GrantedAuthority> authorities =
                userAuthorities(header(request, HEADER_USER_ROLES));
        if (!StringUtils.hasText(userId) || authorities.isEmpty()) {
            LOG.warn("Identidad de usuario incompleta o sin roles validos");
            return;
        }
        register(request, userId, authorities);
    }

    /**
     * Authenticates a microservice from the roles and scopes it declares. The
     * MS role is granted only when X-Service-Scopes carries it; without it the
     * service stays authenticated with its scopes but without ROLE_MS.
     * @param request peticion HTTP entrante
     */
    private void authenticateService(HttpServletRequest request) {
        String serviceId = header(request, HEADER_SERVICE_ID);
        if (!StringUtils.hasText(serviceId)) {
            LOG.warn("Llamada de microservicio sin identificador");
            return;
        }
        register(request, serviceId, serviceAuthorities(header(request, HEADER_SERVICE_SCOPES)));
    }

    /**
     * Traduce los roles del header a autoridades conocidas.
     * @param rawRoles contenido crudo del header de roles
     * @return autoridades validas, vacia si ninguna es reconocida
     */
    private List<GrantedAuthority> userAuthorities(String rawRoles) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (!StringUtils.hasText(rawRoles)) {
            return authorities;
        }
        for (String role : rawRoles.split(VALUE_SEPARATOR)) {
            String candidate = role.trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_USER_ROLES.contains(candidate)) {
                authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + candidate));
            } else if (StringUtils.hasText(candidate)) {
                LOG.warn("Rol no reconocido descartado en el borde");
            }
        }
        return authorities;
    }

    /**
     * Translates X-Service-Scopes into authorities: the MS role becomes
     * ROLE_MS, each allowed platform scope stays a bare authority and each
     * allowed legacy scope becomes a SCOPE_ authority.
     * @param rawScopes contenido crudo del header de scopes
     * @return the derived authorities, empty when none is recognized
     */
    private List<GrantedAuthority> serviceAuthorities(String rawScopes) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (!StringUtils.hasText(rawScopes)) {
            return authorities;
        }
        for (String scope : rawScopes.split(VALUE_SEPARATOR)) {
            String trimmed = scope.trim();
            String candidate = trimmed.toUpperCase(Locale.ROOT);
            if (ROLE_SERVICE.equals(candidate)) {
                authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + ROLE_SERVICE));
            } else if (ALLOWED_BARE_SERVICE_SCOPES.contains(trimmed)) {
                authorities.add(new SimpleGrantedAuthority(trimmed));
            } else if (ALLOWED_SERVICE_SCOPES.contains(candidate)) {
                authorities.add(new SimpleGrantedAuthority(SCOPE_PREFIX + candidate));
            } else if (StringUtils.hasText(candidate)) {
                // A service token carries the scopes of every service it calls,
                // so a scope owned by another service is routine, not a warning.
                LOG.debug("Unrecognized service scope discarded at the edge");
            }
        }
        return authorities;
    }

    /**
     * Registra la autenticacion derivada en el SecurityContext.
     * @param request peticion HTTP entrante
     * @param principal identificador del actor autenticado
     * @param authorities autoridades derivadas del borde
     */
    private void register(HttpServletRequest request, String principal,
                          List<GrantedAuthority> authorities) {
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    /**
     * Lee un header y descarta los espacios sobrantes.
     * @param request peticion HTTP entrante
     * @param name nombre del header a leer
     * @return valor recortado o null si el header no viene
     */
    private String header(HttpServletRequest request, String name) {
        String value = request.getHeader(name);
        return value == null ? null : value.trim();
    }
}
