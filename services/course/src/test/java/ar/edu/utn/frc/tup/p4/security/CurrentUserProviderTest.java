package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrentUserProviderTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final CurrentUserProvider currentUserProvider = new CurrentUserProvider();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getsTheAuthenticatedUserIdentifier() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(USER_ID.toString(), null, List.of()));

        assertEquals(USER_ID, currentUserProvider.getUserId());
    }

    @Test
    void rejectsMissingAuthentication() {
        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> currentUserProvider.getUserId());

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
    }

    @Test
    void rejectsAnInvalidAuthenticatedUserIdentifier() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("not-a-uuid", null, List.of()));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> currentUserProvider.getUserId());

        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatusCode());
    }

    @Test
    void reportsWhetherThePrincipalHoldsAnAuthority() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(USER_ID.toString(), null,
                        List.of(new SimpleGrantedAuthority("course.sections.read"))));

        assertTrue(currentUserProvider.hasAuthority("course.sections.read"));
        assertFalse(currentUserProvider.hasAuthority("course.enrollment.read"));
    }

    @Test
    void holdsNoAuthorityWithoutAuthentication() {
        assertFalse(currentUserProvider.hasAuthority("course.sections.read"));
    }
}
