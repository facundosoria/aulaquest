package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Extreme security, boundary, and adversarial tests for
 * {@link GatewayIdentityFilter}.
 * Verifies header injection attacks, principal spoofing, and context safety.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class GatewayIdentityFilterExtremeSecurityTest {

    private GatewayIdentityFilter filter;

    @BeforeEach
    void setUp() {
        filter = new GatewayIdentityFilter();
        SecurityContextHolder.clearContext();
    }

    private Authentication executeFilter(MockHttpServletRequest request) {
        AtomicReference<Authentication> captured = new AtomicReference<>();
        assertDoesNotThrow(() -> filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> captured.set(
                        SecurityContextHolder.getContext().getAuthentication())));
        return captured.get();
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "guest", "client", "TOKEN", "USER", "SERVICE", " ", ""})
    @DisplayName("doFilter rejects unauthorized or unknown principal types")
    void doFilterRejectsUnknownPrincipalTypes(String invalidPrincipalType) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, invalidPrincipalType);
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @Test
    @DisplayName("doFilter rejects request when principal type header is missing")
    void doFilterRejectsMissingPrincipalTypeHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "' OR '1'='1",
            "<script>alert('xss')</script>",
            "12345",
            "not-a-valid-uuid-at-all",
            "11111111-1111-1111-1111-11111111111Z",
            "null",
            ""
    })
    @DisplayName("doFilter rejects adversarial or non-UUID user id injections")
    void doFilterRejectsMalformedUserIds(String adversarialUserId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, adversarialUserId);
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @Test
    @DisplayName("doFilter rejects uppercase UUIDs to enforce canonical lowercase")
    void doFilterRejectsUppercaseUuid() {
        String uppercaseUuid = UUID.randomUUID().toString().toUpperCase();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, uppercaseUuid);
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @Test
    @DisplayName("doFilter allows user with null or empty roles and yields empty authorities")
    void doFilterAllowsUserWithNullOrEmptyRoles() {
        String validUserId = UUID.randomUUID().toString();
        MockHttpServletRequest nullRolesRequest = new MockHttpServletRequest();
        nullRolesRequest.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        nullRolesRequest.addHeader(IdentityHeaders.USER_ID, validUserId);

        Authentication authNull = executeFilter(nullRolesRequest);
        assertThat(authNull).isNotNull();
        assertThat(authNull.getPrincipal()).isEqualTo(validUserId);
        assertThat(authNull.getAuthorities()).isEmpty();

        MockHttpServletRequest emptyRolesRequest = new MockHttpServletRequest();
        emptyRolesRequest.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        emptyRolesRequest.addHeader(IdentityHeaders.USER_ID, validUserId);
        emptyRolesRequest.addHeader(IdentityHeaders.USER_ROLES, "");

        Authentication authEmpty = executeFilter(emptyRolesRequest);
        assertThat(authEmpty).isNotNull();
        assertThat(authEmpty.getPrincipal()).isEqualTo(validUserId);
        assertThat(authEmpty.getAuthorities()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "STUDENT,",
            ",STUDENT",
            "STUDENT,,ADMIN",
            "STUDENT, ADMIN",
            "STUDENT\tADMIN",
            "STUDENT\nADMIN"
    })
    @DisplayName("doFilter rejects invalid authority delimiters and trailing commas")
    void doFilterRejectsInvalidAuthorityFormatting(String malformedRoles) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());
        request.addHeader(IdentityHeaders.USER_ROLES, malformedRoles);

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "service with spaces",
            " service",
            "service ",
            "\tservice",
            ""
    })
    @DisplayName("doFilter rejects invalid or whitespace-padded service identifiers")
    void doFilterRejectsInvalidServiceIdentifiers(String invalidServiceId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, invalidServiceId);
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "challenges.read");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNull();
    }

    @Test
    @DisplayName("doFilter handles service authentication with null scopes header")
    void doFilterAllowsServiceWithNullScopesHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "accounting-service");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isEqualTo("accounting-service");
        assertThat(auth.getAuthorities()).isEmpty();
    }

    @Test
    @DisplayName("doFilter maps multiple service scopes preserving MS as role")
    void doFilterMapsMultipleServiceScopesCorrectly() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "roadmap-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "roadmap.read,MS,roadmap.write");

        Authentication auth = executeFilter(request);
        assertThat(auth).isNotNull();
        assertThat(auth.getPrincipal()).isEqualTo("roadmap-service");

        List<String> authorityStrings = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .toList();

        assertThat(authorityStrings).containsExactly(
                "roadmap.read",
                "ROLE_MS",
                "roadmap.write");
    }

    @Test
    @DisplayName("doFilter guarantees complete thread-local cleanup after filter execution")
    void doFilterGuaranteesThreadLocalCleanup() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");

        executeFilter(request);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
