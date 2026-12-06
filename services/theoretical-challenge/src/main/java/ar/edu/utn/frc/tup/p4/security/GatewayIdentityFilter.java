package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Arma la identidad de quien llama a partir de los headers que inyecta el gateway.
 *
 * <p>Implementa DEC-08: el microservicio no valida el JWT. De eso se encarga el
 * gateway, que despues nos pasa el resultado en headers. Aca solo los leemos y
 * los convertimos en un {@code Authentication} para que Spring Security pueda
 * autorizar con {@code hasRole} y {@code hasAuthority}.</p>
 *
 * <p>El mapeo de roles sigue DEC-05: un rol {@code MS} se convierte en la
 * autoridad {@code ROLE_MS}. Los scopes entran como autoridades con su nombre
 * literal, igual que declara {@code @RequirePermission.serviceScopes}; no son
 * roles y se respeta la grafia exacta que llega del gateway.</p>
 *
 * <p><strong>CI-78 - no protejas nada con {@code hasRole('MS')} a secas.</strong>
 * Este filtro le da {@code ROLE_MS} a TODO principal de tipo servicio, traiga
 * scopes o no. Sumado a que dentro de {@code backend_net} cualquiera de los
 * catorce puede afirmar ser un servicio, {@code ROLE_MS} solo significa "alguien
 * dijo que es un microservicio". Toda operacion entre servicios se autoriza
 * ademas con su scope literal en {@code hasAuthority}. Queda abierto con el G12 que
 * scopes existen y quien los asigna; si el gateway no los emite, esta decision
 * no se puede cumplir y volvemos a depender solo de la firma (CI-77).</p>
 *
 * <p><strong>Lo que este filtro NO hace (CI-77):</strong> no prueba que la
 * request haya entrado por el gateway. Los headers los puede escribir cualquiera
 * que nos alcance por la red, y en {@code backend_net} nos alcanzan los otros
 * trece servicios. Sirve para saber <em>quien afirma ser</em> el que llama, no
 * <em>por donde entro</em>. Donde el origen importa de verdad hace falta una
 * prueba criptografica aparte; el caso concreto es el despacho del cierre de
 * intento del G09 en HU16, que ademas exige firma.</p>
 *
 * <p>No es un {@code @Component} a proposito: Spring Boot registra cualquier
 * bean de tipo {@code Filter} tambien como filtro de servlet, aparte de la
 * cadena de seguridad. Lo instancia {@code SecurityConfig}, que es el unico que
 * tiene que saber en que orden corre.</p>
 *
 * <p>Si los headers no vienen o vienen incompletos, el filtro no autentica a
 * nadie y deja seguir la cadena: la decision de rechazar o no es de
 * {@code SecurityConfig}, no de aca.</p>
 */
// AtLeastOneConstructor pide un constructor y UnnecessaryConstructor rechaza el
// constructor vacio que pediria esa regla. Como no tenemos estado que inicializar,
// se suprime la primera: cumplir las dos a la vez no es posible.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class GatewayIdentityFilter extends OncePerRequestFilter {

    /**
     * Prefijo que Spring Security espera en las autoridades que son roles. Publico para que quien lee un rol de
     * plataforma de la autenticacion (issue #169) arme la autoridad igual que este filtro.
     */
    public static final String ROLE_PREFIX = "ROLE_";

    /** HU112: the canonical textual UUID; {@link UUID#fromString} alone accepts shortened forms. */
    private static final Pattern UUID_PATTERN =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    @Override
    protected void doFilterInternal(final HttpServletRequest request,
                                    final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        AgentContext.set(request.getHeader(IdentityHeaders.AGENT_CLIENT_ID));
        try {
            authenticate(request);
            filterChain.doFilter(request, response);
        } finally {
            AgentContext.clear();
        }
    }

    private void authenticate(final HttpServletRequest request) {
        final String type = trimmed(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE));
        if (type == null) {
            return;
        }

        final GatewayPrincipal principal;
        final List<GrantedAuthority> authorities;

        if (IdentityHeaders.PRINCIPAL_TYPE_USER.equals(type)) {
            final String userId = trimmed(request.getHeader(IdentityHeaders.USER_ID));
            if (userId == null) {
                return;
            }
            principal = new GatewayPrincipal(IdentityHeaders.PRINCIPAL_TYPE_USER, userId,
                    organization(request.getHeader(IdentityHeaders.ORGANIZATION_ID)));
            authorities = roles(request.getHeader(IdentityHeaders.USER_ROLES));
        } else if (IdentityHeaders.PRINCIPAL_TYPE_SERVICE.equals(type)) {
            final String serviceId = trimmed(request.getHeader(IdentityHeaders.SERVICE_ID));
            if (serviceId == null) {
                return;
            }
            principal = new GatewayPrincipal(IdentityHeaders.PRINCIPAL_TYPE_SERVICE, serviceId,
                    organization(request.getHeader(IdentityHeaders.ORGANIZATION_ID)));
            authorities = new ArrayList<>(roles("MS"));
            authorities.addAll(scopes(request.getHeader(IdentityHeaders.SERVICE_SCOPES)));
        } else {
            // Un tipo que no conocemos no es "cualquier cosa vale": no autenticamos.
            return;
        }

        final UsernamePasswordAuthenticationToken auth =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
        final SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
    }

    private static List<GrantedAuthority> roles(final String raw) {
        // Los roles si se normalizan a mayusculas: ROLE_PROFESSOR es la convencion
        // de Spring Security y el gateway puede mandarlos de cualquier forma.
        return authorities(raw, ROLE_PREFIX, true);
    }

    private static List<GrantedAuthority> scopes(final String raw) {
        // Los scopes son identificadores externos; se comparan literalmente con serviceScopes.
        return authorities(raw, "", false);
    }

    private static List<GrantedAuthority> authorities(final String raw,
                                                     final String prefix,
                                                     final boolean normalize) {
        final List<GrantedAuthority> result = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return result;
        }
        Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> normalize ? value.toUpperCase(Locale.ROOT) : value)
                .map(value -> value.startsWith(prefix) ? value : prefix + value)
                .distinct()
                .forEach(value -> result.add(new SimpleGrantedAuthority(value)));
        return result;
    }

    /**
     * HU112 - The organization header as a UUID. A malformed value is treated as missing, which person routes
     * answer with the generic 404.
     *
     * @param raw the header value
     * @return the organization, or {@code null} if absent or malformed
     */
    private static UUID organization(final String raw) {
        final String value = trimmed(raw);
        if (value == null || !UUID_PATTERN.matcher(value).matches()) {
            return null;
        }
        return UUID.fromString(value);
    }

    private static String trimmed(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
