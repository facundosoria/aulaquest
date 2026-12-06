package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ReportScopeGuardTest {

    @Mock
    private ReportScopeResolver resolver;

    @InjectMocks
    private ReportScopeGuard guard;

    private static void authenticate(String userId, String authority) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(userId,
                null, List.of(new SimpleGrantedAuthority(authority))));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("resolve - the answer of the shared resolver is the scope, whatever the role")
    void resolve_courseAsked_delegatesToTheSharedResolver() {
        // GIVEN
        when(resolver.resolveUnapplied("c-1")).thenReturn(ReportScope.ofCourse("c-1"));

        // WHEN
        ReportScope scope = guard.resolve("c-1");

        // THEN
        assertEquals(ReportScope.ofCourse("c-1"), scope);
    }

    @Test
    @DisplayName("resolve - no course asked: the platform is asked to the resolver as it came, null")
    void resolve_noCourse_asksTheResolverForThePlatform() {
        // GIVEN
        when(resolver.resolveUnapplied(null)).thenReturn(ReportScope.all());

        // WHEN
        ReportScope scope = guard.resolve(null);

        // THEN
        assertEquals(ReportScope.all(), scope);
        verify(resolver).resolveUnapplied(null);
    }

    @Test
    @DisplayName("resolve - the 403 of the resolver reaches the caller untouched")
    void resolve_resolverDenies_propagatesAccessDenied() {
        // GIVEN
        when(resolver.resolveUnapplied("c-other")).thenThrow(new AccessDeniedException("Not a course of the caller"));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> guard.resolve("c-other"));
    }

    @Test
    @DisplayName("callerId - without authentication nothing is answered")
    void callerId_noAuthentication_throwsAccessDenied() {
        // GIVEN no authentication in the security context

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> guard.callerId());
    }

    @Test
    @DisplayName("callerId - an unauthenticated token is rejected")
    void callerId_unauthenticatedToken_throwsAccessDenied() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated("usr-1", null));

        // WHEN / THEN
        assertThrows(AccessDeniedException.class, () -> guard.callerId());
    }

    @Test
    @DisplayName("callerId - the caller is the user the Gateway authenticated")
    void callerId_authenticatedUser_returnsItsId() {
        // GIVEN
        authenticate("prof-7", "ROLE_PROFESSOR");

        // WHEN
        String callerId = guard.callerId();

        // THEN
        assertEquals("prof-7", callerId);
    }

    @Test
    @DisplayName("resolve - a blank course is delegated to the resolver untouched")
    void resolve_blankCourse_delegatesAsIs() {
        // GIVEN
        when(resolver.resolveUnapplied("   ")).thenReturn(ReportScope.all());

        // WHEN
        ReportScope scope = guard.resolve("   ");

        // THEN
        assertEquals(ReportScope.all(), scope);
        verify(resolver).resolveUnapplied("   ");
    }
}
