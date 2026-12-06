package ar.edu.utn.frc.tup.p4.configs;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for GatewayAuthenticationFilter (US-03 T1).
 */
public class GatewayAuthenticationFilterTest {

    private GatewayAuthenticationFilter filter;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    /** Captures the filter's log events when a test asks for it; detached in tearDown. */
    private ListAppender<ILoggingEvent> logAppender;

    /** Level of the filter's logger before the capture, restored in tearDown. */
    private Level previousLogLevel;

    @BeforeEach
    void setUp() {
        filter = new GatewayAuthenticationFilter(new GatewayTrustProperties());
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        SecurityContextHolder.clearContext();
    }

    private GatewayAuthenticationFilter filterWithSecret(String secret) {
        GatewayTrustProperties properties = new GatewayTrustProperties();
        properties.setSharedSecret(secret);
        return new GatewayAuthenticationFilter(properties);
    }

    private void givenAdminHeaders() {
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-admin");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        MDC.clear();
        if (logAppender != null) {
            Logger filterLogger = filterLogger();
            filterLogger.detachAppender(logAppender);
            filterLogger.setLevel(previousLogLevel);
        }
    }

    /**
     * Un ADMIN propagado por el Gateway queda autenticado localmente.
     */
    @Test
    @DisplayName("Usuario ADMIN del Gateway obtiene ROLE_ADMIN")
    public void doFilter_conUsuarioAdmin_autenticaConRolAdmin() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-admin-8831");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "El borde debio autenticar al ADMIN");
        assertEquals("usr-admin-8831", authentication.getName());
        assertEquals(Set.of("ROLE_ADMIN"), authorities(authentication));
        assertTrue(authentication.isAuthenticated());
    }

    /**
     * El rol AUDITOR no existe en el contrato cerrado con T01.
     */
    @Test
    @DisplayName("Rol inexistente AUDITOR no autentica")
    public void doFilter_conRolNoReconocido_noAutentica() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-1");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "AUDITOR");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Unknown roles are discarded without dropping the valid ones.
     */
    @Test
    @DisplayName("Mixed roles keep only the ones of the Gateway v3 contract")
    public void doFilter_withMixedRoles_keepsOnlyContractRoles() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-2");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN,AUDITOR,PROFESSOR");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The valid roles must survive");
        assertEquals(Set.of("ROLE_ADMIN", "ROLE_PROFESSOR"), authorities(authentication));
    }

    /**
     * Every person role of the Gateway v3 contract is accepted.
     */
    @Test
    @DisplayName("GESTOR, PROFESSOR and STUDENT are accepted as contract roles")
    public void doFilter_withEveryContractRole_grantsEachRole() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-6");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN,GESTOR,PROFESSOR,STUDENT");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The contract roles must authenticate");
        assertEquals(Set.of("ROLE_ADMIN", "ROLE_GESTOR", "ROLE_PROFESSOR", "ROLE_STUDENT"),
                authorities(authentication));
    }

    /**
     * The legacy Spanish role names are no longer part of the contract.
     */
    @Test
    @DisplayName("Legacy PROFESOR and ALUMNO role names leave no identity")
    public void doFilter_withLegacyRoleNames_doesNotAuthenticate() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-7");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "PROFESOR,ALUMNO");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Sin tipo de actor la peticion sigue siendo anonima.
     */
    @Test
    @DisplayName("Sin X-Principal-Type no hay identidad local")
    public void doFilter_sinHeaderDeTipoDeActor_noAutentica() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-3");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Un juego de headers incompleto se rechaza por completo.
     */
    @Test
    @DisplayName("Usuario sin X-User-Id no autentica")
    public void doFilter_conUsuarioSinIdentificador_noAutentica() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "user");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * A microservice declaring MS in X-Service-Scopes gets ROLE_MS plus its scopes.
     */
    @Test
    @DisplayName("A service declaring MS gets ROLE_MS and its scopes")
    public void doFilter_withServiceDeclaringMs_grantsServiceRoleAndScopes() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "challenge-service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES, "MS,READ_PARAMS");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals("challenge-service", authentication.getName());
        assertEquals(Set.of("ROLE_MS", "SCOPE_READ_PARAMS"), authorities(authentication));
    }

    /**
     * MS is read from the header, never assumed for a service caller.
     */
    @Test
    @DisplayName("A service without MS stays authenticated with its scopes but without ROLE_MS")
    public void doFilter_withServiceWithoutMs_grantsScopesWithoutServiceRole() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "challenge-service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES, "READ_PARAMS");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The service identity must still be registered");
        assertEquals(Set.of("SCOPE_READ_PARAMS"), authorities(authentication));
    }

    /**
     * The MS role is normalized like any other value of the header.
     */
    @Test
    @DisplayName("A lowercase ms with spaces is normalized to ROLE_MS")
    public void doFilter_withLowercaseMs_normalizesToServiceRole() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "llm-service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES, " ms ");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The service must be authenticated");
        assertEquals(Set.of("ROLE_MS"), authorities(authentication));
    }

    /**
     * Platform scopes travel as bare authorities (header contract of T01):
     * granted verbatim, without upper-casing and without the SCOPE_ prefix.
     */
    @Test
    @DisplayName("A platform scope is granted as a bare authority, exactly as it arrives")
    public void doFilter_withPlatformScope_grantsBareAuthority() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "engine-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS, backoffice.parameters.read ");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS", "backoffice.parameters.read"), authorities(authentication));
    }

    /**
     * The scope of the organization Git integration is also a bare platform scope.
     */
    @Test
    @DisplayName("The Git organization repository scope is granted as a bare authority")
    public void doFilter_withGitOrganizationRepositoryScope_grantsBareAuthority() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "tpi-practical-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,backoffice.git.organization-repository.read");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS", "backoffice.git.organization-repository.read"), authorities(authentication));
    }

    @Test
    @DisplayName("The removed global repository scope is not granted as an authority")
    public void doFilter_withOldGlobalRepositoryScope_doesNotGrantIt() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "tpi-practical-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,backoffice.git.global-repository.read");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS"), authorities(authentication));
    }

    /**
     * The legacy scope and the platform scope coexist while callers migrate.
     */
    @Test
    @DisplayName("The legacy READ_PARAMS and the platform scope are both granted")
    public void doFilter_withLegacyAndPlatformScopes_grantsBoth() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "engine-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,READ_PARAMS,backoffice.parameters.read");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS", "SCOPE_READ_PARAMS", "backoffice.parameters.read"),
                authorities(authentication));
    }

    /**
     * Bare authorities are matched case-sensitively: an upper-cased variant is
     * not the platform scope and must not survive as SCOPE_ either.
     */
    @Test
    @DisplayName("An upper-cased platform scope is discarded")
    public void doFilter_withUpperCasedPlatformScope_discardsIt() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "engine-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,BACKOFFICE.PARAMETERS.READ");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS"), authorities(authentication));
    }

    /**
     * Platform scopes are still checked against the allow list.
     */
    @Test
    @DisplayName("A platform scope outside the allow list is discarded")
    public void doFilter_withUnknownPlatformScope_discardsIt() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "engine-challenge");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,backoffice.parameters.write");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "The edge must authenticate the microservice");
        assertEquals(Set.of("ROLE_MS"), authorities(authentication));
    }

    /**
     * Un microservicio sin identificador no obtiene identidad.
     */
    @Test
    @DisplayName("Microservicio sin X-Service-Id no autentica")
    public void doFilter_conMicroservicioSinIdentificador_noAutentica() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES, "READ_PARAMS");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Un tipo de actor fuera del contrato se descarta.
     */
    @Test
    @DisplayName("Tipo de actor desconocido no autentica")
    public void doFilter_conTipoDeActorDesconocido_noAutentica() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "robot");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, "usr-4");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, "ADMIN");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Header values are normalized before being compared.
     */
    @Test
    @DisplayName("Lowercase roles with spaces are normalized")
    public void doFilter_withLowercaseRolesAndSpaces_normalizesAuthorities() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "User");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ID, " usr-5 ");
        request.addHeader(GatewayAuthenticationFilter.HEADER_USER_ROLES, " admin , professor ");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "Normalization must allow the authentication");
        assertEquals("usr-5", authentication.getName());
        assertEquals(Set.of("ROLE_ADMIN", "ROLE_PROFESSOR"), authorities(authentication));
    }

    /**
     * La correlacion viaja por el MDC y se limpia al terminar.
     */
    @Test
    @DisplayName("Correlacion se propaga al MDC y se limpia despues")
    public void doFilter_conHeadersDeCorrelacion_losPropagaAlMdcYLuegoLimpia() throws Exception {
        // GIVEN
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, "c7b2377a-6bdf");
        request.addHeader(GatewayAuthenticationFilter.HEADER_TRACEPARENT, traceparent);
        String[] captured = new String[2];
        FilterChain capturingChain = (req, res) -> {
            captured[0] = MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID);
            captured[1] = MDC.get(GatewayAuthenticationFilter.MDC_TRACEPARENT);
        };

        // WHEN
        filter.doFilter(request, response, capturingChain);

        // THEN
        assertEquals("c7b2377a-6bdf", captured[0]);
        assertEquals(traceparent, captured[1]);
        assertNull(MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID));
        assertNull(MDC.get(GatewayAuthenticationFilter.MDC_TRACEPARENT));
    }

    /**
     * The longest X-Request-Id the contract allows still reaches the MDC.
     */
    @Test
    @DisplayName("A 64-character X-Request-Id is the upper bound and reaches the MDC")
    public void doFilter_withRequestIdAtMaxLength_propagatesItToMdc() throws Exception {
        // GIVEN
        String requestId = "a".repeat(64);
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, requestId);

        // WHEN
        String captured = requestIdSeenByChain();

        // THEN
        assertEquals(requestId, captured);
    }

    /**
     * One character over the limit is discarded.
     */
    @Test
    @DisplayName("A 65-character X-Request-Id is discarded from the MDC")
    public void doFilter_withRequestIdOverMaxLength_discardsIt() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, "a".repeat(65));

        // WHEN
        String captured = requestIdSeenByChain();

        // THEN
        assertNull(captured);
    }

    /**
     * Characters outside [A-Za-z0-9._-] are rejected, so they never reach logs.
     */
    @Test
    @DisplayName("An X-Request-Id with forbidden characters is discarded from the MDC")
    public void doFilter_withRequestIdWithForbiddenCharacters_discardsIt() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, "abc 123<script>");

        // WHEN
        String captured = requestIdSeenByChain();

        // THEN
        assertNull(captured);
    }

    /**
     * Dots, dashes and underscores are part of the allowed alphabet.
     */
    @Test
    @DisplayName("An X-Request-Id with dots, dashes and underscores is accepted")
    public void doFilter_withRequestIdWithAllowedSymbols_propagatesItToMdc() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, "req_01.a-B");

        // WHEN
        String captured = requestIdSeenByChain();

        // THEN
        assertEquals("req_01.a-B", captured);
    }

    /**
     * A discarded X-Request-Id never blocks the identity of the request.
     */
    @Test
    @DisplayName("An invalid X-Request-Id does not prevent the authentication")
    public void doFilter_withInvalidRequestId_stillAuthenticates() throws Exception {
        // GIVEN
        givenAdminHeaders();
        request.addHeader(GatewayAuthenticationFilter.HEADER_REQUEST_ID, "bad id");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * El filtro nunca corta la cadena, aun sin identidad valida.
     */
    @Test
    @DisplayName("La cadena continua aunque no haya identidad")
    public void doFilter_sinIdentidad_continuaLaCadena() throws Exception {
        // GIVEN
        MockFilterChain chain = new MockFilterChain();

        // WHEN
        filter.doFilter(request, response, chain);

        // THEN
        assertNotNull(chain.getRequest(), "La peticion debio seguir la cadena");
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Con secreto configurado y header correcto, el borde confia.
     */
    @Test
    @DisplayName("Con secreto compartido correcto se autentica")
    public void doFilter_conSecretoCorrecto_autentica() throws Exception {
        // GIVEN
        givenAdminHeaders();
        request.addHeader("X-Gateway-Auth", "s3cr3t");

        // WHEN
        filterWithSecret("s3cr3t").doFilter(request, response, new MockFilterChain());

        // THEN
        assertNotNull(SecurityContextHolder.getContext().getAuthentication(),
                "El origen acreditado debio permitir autenticar");
    }

    /**
     * Sin el header del secreto la identidad se descarta por completo.
     */
    @Test
    @DisplayName("Con secreto configurado y header ausente no autentica")
    public void doFilter_conSecretoConfiguradoYSinHeader_noAutentica() throws Exception {
        // GIVEN
        givenAdminHeaders();

        // WHEN
        filterWithSecret("s3cr3t").doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "Sin acreditar origen no debe confiarse en los headers");
    }

    /**
     * Un secreto incorrecto no habilita la suplantacion de identidad.
     */
    @Test
    @DisplayName("Con secreto incorrecto no autentica")
    public void doFilter_conSecretoIncorrecto_noAutentica() throws Exception {
        // GIVEN
        givenAdminHeaders();
        request.addHeader("X-Gateway-Auth", "otro-secreto");

        // WHEN
        filterWithSecret("s3cr3t").doFilter(request, response, new MockFilterChain());

        // THEN
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    /**
     * Sin secreto configurado el comportamiento previo se mantiene.
     */
    @Test
    @DisplayName("Sin secreto configurado el borde sigue funcionando")
    public void doFilter_sinSecretoConfigurado_mantieneElComportamiento() throws Exception {
        // GIVEN
        givenAdminHeaders();

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "Sin secreto no debe rechazarse la identidad");
        assertEquals(Set.of("ROLE_ADMIN"), authorities(authentication));
    }

    /**
     * Los scopes se validan igual que los roles, contra una lista.
     */
    @Test
    @DisplayName("Un scope no reconocido se descarta")
    public void doFilter_conScopeNoReconocido_loDescarta() throws Exception {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "challenge-service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,READ_PARAMS,WRITE_EVERYTHING");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(authentication, "El microservicio debio autenticarse");
        assertEquals(Set.of("ROLE_MS", "SCOPE_READ_PARAMS"), authorities(authentication),
                "Solo deben sobrevivir los scopes de la lista permitida");
    }

    /**
     * A service token carries the scopes of every service it calls, so a scope
     * owned by another service is routine: it is logged at DEBUG, not as WARN.
     */
    @Test
    @DisplayName("A scope owned by another service is logged at DEBUG, never as WARN")
    public void doFilter_withScopeOfAnotherService_logsDiscardAtDebug() throws Exception {
        // GIVEN
        captureFilterLogsFromDebug();
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_ID, "engine-challenge-service");
        request.addHeader(GatewayAuthenticationFilter.HEADER_SERVICE_SCOPES,
                "MS,READ_PARAMS,roadmap.gate.read");

        // WHEN
        filter.doFilter(request, response, new MockFilterChain());

        // THEN
        assertEquals(1, logAppender.list.size(), "Only the foreign scope must be logged");
        ILoggingEvent event = logAppender.list.get(0);
        assertEquals(Level.DEBUG, event.getLevel());
        assertEquals("Unrecognized service scope discarded at the edge", event.getFormattedMessage());
    }

    private Logger filterLogger() {
        return (Logger) LoggerFactory.getLogger(GatewayAuthenticationFilter.class);
    }

    private void captureFilterLogsFromDebug() {
        Logger filterLogger = filterLogger();
        previousLogLevel = filterLogger.getLevel();
        filterLogger.setLevel(Level.DEBUG);
        logAppender = new ListAppender<>();
        logAppender.start();
        filterLogger.addAppender(logAppender);
    }

    private String requestIdSeenByChain() throws Exception {
        String[] captured = new String[1];
        FilterChain capturingChain = (req, res) -> captured[0] = MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID);
        filter.doFilter(request, response, capturingChain);
        return captured[0];
    }

    private Set<String> authorities(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
    }
}
