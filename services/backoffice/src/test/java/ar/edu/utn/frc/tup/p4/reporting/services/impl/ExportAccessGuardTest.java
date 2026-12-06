package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for ExportAccessGuard")
class ExportAccessGuardTest {

    private final ExportAccessGuard guard = new ExportAccessGuard();

    @Mock
    private Authentication authentication;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static Authentication caller(String userId, String authority) {
        return new UsernamePasswordAuthenticationToken(userId, null, List.of(new SimpleGrantedAuthority(authority)));
    }

    @Test
    @DisplayName("currentCaller returns the authenticated caller of the request")
    void currentCaller_authenticated_returnsIt() {
        // GIVEN
        Authentication professor = caller("usr-1", "ROLE_PROFESSOR");
        SecurityContextHolder.getContext().setAuthentication(professor);

        // WHEN
        Authentication result = guard.currentCaller();

        // THEN
        assertSame(professor, result);
    }

    @Test
    @DisplayName("currentCaller without authentication throws AccessDeniedException")
    void currentCaller_noAuthentication_throwsAccessDenied() {
        // GIVEN
        SecurityContextHolder.clearContext();

        // WHEN
        Executable action = guard::currentCaller;

        // THEN
        assertThrows(AccessDeniedException.class, action);
    }

    @Test
    @DisplayName("currentCaller with an unauthenticated token throws AccessDeniedException")
    void currentCaller_unauthenticatedToken_throwsAccessDenied() {
        // GIVEN
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.unauthenticated("usr-1", null));

        // WHEN
        Executable action = guard::currentCaller;

        // THEN
        assertThrows(AccessDeniedException.class, action);
    }

    @Test
    @DisplayName("isAdmin accepts ADMIN with and without the ROLE_ prefix")
    void isAdmin_adminAuthority_returnsTrue() {
        // GIVEN
        Authentication prefixed = caller("usr-1", "ROLE_ADMIN");
        Authentication plain = caller("usr-2", "ADMIN");

        // WHEN
        boolean prefixedIsAdmin = guard.isAdmin(prefixed);
        boolean plainIsAdmin = guard.isAdmin(plain);

        // THEN
        assertTrue(prefixedIsAdmin);
        assertTrue(plainIsAdmin);
    }

    @Test
    @DisplayName("isAdmin is false for a professor and for no caller")
    void isAdmin_professorOrNull_returnsFalse() {
        // GIVEN
        Authentication professor = caller("usr-1", "ROLE_PROFESSOR");

        // WHEN
        boolean professorIsAdmin = guard.isAdmin(professor);
        boolean nobodyIsAdmin = guard.isAdmin(null);

        // THEN
        assertFalse(professorIsAdmin);
        assertFalse(nobodyIsAdmin);
    }

    @Test
    @DisplayName("isAdmin is false when the caller has no authorities")
    void isAdmin_nullAuthorities_returnsFalse() {
        // GIVEN
        when(authentication.getAuthorities()).thenReturn(null);

        // WHEN
        boolean result = guard.isAdmin(authentication);

        // THEN
        assertFalse(result);
    }

    @Test
    @DisplayName("checkJobAccess lets the requester of the job through")
    void checkJobAccess_requester_passes() {
        // GIVEN
        Authentication professor = caller("usr-1", "ROLE_PROFESSOR");

        // WHEN
        Executable action = () -> guard.checkJobAccess("usr-1", professor);

        // THEN
        assertDoesNotThrow(action);
    }

    @Test
    @DisplayName("checkJobAccess lets an ADMIN access any job")
    void checkJobAccess_admin_passes() {
        // GIVEN
        Authentication admin = caller("usr-admin", "ROLE_ADMIN");

        // WHEN
        Executable action = () -> guard.checkJobAccess("usr-1", admin);

        // THEN
        assertDoesNotThrow(action);
    }

    @Test
    @DisplayName("checkJobAccess rejects a professor asking for another user's job")
    void checkJobAccess_otherProfessor_throwsAccessDenied() {
        // GIVEN
        Authentication otherProfessor = caller("usr-2", "ROLE_PROFESSOR");

        // WHEN
        Executable action = () -> guard.checkJobAccess("usr-1", otherProfessor);

        // THEN
        assertThrows(AccessDeniedException.class, action);
    }

    @Test
    @DisplayName("isAdmin matches the admin authority ignoring case")
    void isAdmin_lowercaseRoleAuthority_returnsTrue() {
        // GIVEN
        Authentication lowercase = caller("usr-1", "role_admin");

        // WHEN
        boolean result = guard.isAdmin(lowercase);

        // THEN
        assertTrue(result);
    }

    @Test
    @DisplayName("isAdmin is false for a caller with an empty authority list")
    void isAdmin_emptyAuthorities_returnsFalse() {
        // GIVEN
        Authentication noAuthorities = new UsernamePasswordAuthenticationToken("usr-1", null, List.of());

        // WHEN
        boolean result = guard.isAdmin(noAuthorities);

        // THEN
        assertFalse(result);
    }

    @Test
    @DisplayName("checkJobAccess lets an admin through even with a null requester id")
    void checkJobAccess_adminNullRequester_passes() {
        // GIVEN
        Authentication admin = caller("usr-admin", "ROLE_ADMIN");

        // WHEN
        Executable action = () -> guard.checkJobAccess(null, admin);

        // THEN
        assertDoesNotThrow(action);
    }
}
