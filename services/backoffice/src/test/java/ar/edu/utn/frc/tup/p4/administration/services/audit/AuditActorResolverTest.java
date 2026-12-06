package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/** Verifies shared actor identity and safe thread-local fallbacks. */
@Tag("unit")
@DisplayName("Audit actor resolver")
@ExtendWith(MockitoExtension.class)
class AuditActorResolverTest {

    /** Stateless component under test. */
    @InjectMocks
    private AuditActorResolver resolver;

    /** Trusted request associated with the current authentication. */
    private MockHttpServletRequest request;

    /** Installs an empty request and clears previous authentication. */
    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    /** Prevents actor state from leaking across tests. */
    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    /** Checks every person role supported by the Gateway.
     * @param role trusted person role
     */
    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    @DisplayName("Person identities retain their principal ID and role")
    void current_personRole_returnsPerson(String role) {
        // GIVEN
        authenticate("user-id", "ROLE_" + role, "SCOPE_READ_PARAMS");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertEquals("user-id", actor.getActorId());
        assertEquals(role, actor.getActorRole());
        assertEquals(AuditActorKind.PERSON, actor.getActorKind());
    }

    /** Preserves the deterministic role ordering of both auditors. */
    @Test
    @DisplayName("Multiple person roles use alphabetical order")
    void current_multipleRoles_returnsFirstSortedRole() {
        // GIVEN
        authenticate("user-id", "ROLE_STUDENT", "ROLE_GESTOR", "ROLE_ADMIN");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertEquals("ADMIN", actor.getActorRole());
    }

    /** Rejects non-person authorities as person roles. */
    @Test
    @DisplayName("Scopes and unsupported roles do not become person roles")
    void current_noSupportedRole_returnsNullRole() {
        // GIVEN
        authenticate("user-id", "ROLE_UNKNOWN", "backoffice.alerts.write");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertNull(actor.getActorRole());
        assertEquals(AuditActorKind.PERSON, actor.getActorKind());
    }

    /** Checks header-based services with and without legacy system IDs.
     * @param actorId service client identifier
     */
    @ParameterizedTest
    @ValueSource(strings = {"service-id", "SYSTEM_JOB"})
    @DisplayName("A service header takes precedence over system markers")
    void current_serviceHeader_returnsService(String actorId) {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "SERVICE");
        authenticate(actorId, "SCOPE_READ_PARAMS");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertEquals(actorId, actor.getActorId());
        assertEquals("MS", actor.getActorRole());
        assertEquals(AuditActorKind.SERVICE, actor.getActorKind());
    }

    /** Preserves threshold auditors' authority-based service identities. */
    @Test
    @DisplayName("The trusted MS authority identifies a service")
    void current_serviceAuthority_returnsService() {
        // GIVEN
        authenticate("service-id", "ROLE_MS");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertEquals("service-id", actor.getActorId());
        assertEquals("MS", actor.getActorRole());
        assertEquals(AuditActorKind.SERVICE, actor.getActorKind());
    }

    /** Retains all legacy system markers without trimming the recorded ID.
     * @param actorId background identity
     */
    @ParameterizedTest
    @ValueSource(strings = {"SYSTEM", "system", "SYSTEM_SEED", " SYSTEM_JOB_1 ", "", " "})
    @DisplayName("Legacy background identities remain system actors")
    void current_systemId_returnsSystem(String actorId) {
        // GIVEN
        authenticate(actorId, "ROLE_ADMIN");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertEquals(actorId, actor.getActorId());
        assertNull(actor.getActorRole());
        assertEquals(AuditActorKind.SYSTEM, actor.getActorKind());
    }

    /** Covers missing authentication even when a service header is present. */
    @Test
    @DisplayName("A request without authentication has no actor identity")
    void current_noAuthentication_returnsSystemWithNulls() {
        // GIVEN
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertSystemWithoutIdentity(actor);
    }

    /** Covers background threads carrying no servlet request. */
    @Test
    @DisplayName("Authentication without a request safely falls back to system")
    void current_noRequest_returnsSystemWithNulls() {
        // GIVEN
        authenticate("user-id", "ROLE_ADMIN");
        RequestContextHolder.resetRequestAttributes();
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertSystemWithoutIdentity(actor);
    }

    /** Covers request attributes that do not represent an HTTP request. */
    @Test
    @DisplayName("Non-servlet request attributes safely fall back to system")
    void current_nonServletRequest_returnsSystemWithNulls() {
        // GIVEN
        authenticate("user-id", "ROLE_ADMIN");
        RequestContextHolder.setRequestAttributes(mock(RequestAttributes.class));
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertSystemWithoutIdentity(actor);
    }

    /** Does not treat an unverified token as a person. */
    @Test
    @DisplayName("Unauthenticated tokens safely fall back to system")
    void current_unauthenticatedToken_returnsSystemWithNulls() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated("user-id", null));
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertSystemWithoutIdentity(actor);
    }

    /** Does not record Spring's anonymous principal as a person. */
    @Test
    @DisplayName("Anonymous authentication safely falls back to system")
    void current_anonymousToken_returnsSystemWithNulls() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        // WHEN
        AuditActor actor = resolver.current();
        // THEN
        assertSystemWithoutIdentity(actor);
    }

    /** Registers a trusted authenticated identity.
     * @param actorId principal ID
     * @param authorities granted roles and scopes
     */
    private void authenticate(String actorId, String... authorities) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                actorId, null, AuthorityUtils.createAuthorityList(authorities)));
    }

    /** Checks that missing trusted context does not fabricate identity.
     * @param actor resolved fallback
     */
    private void assertSystemWithoutIdentity(AuditActor actor) {
        assertNull(actor.getActorId());
        assertNull(actor.getActorRole());
        assertEquals(AuditActorKind.SYSTEM, actor.getActorKind());
    }
}
