package com.utn.socialnotifications.chat.directory.global;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ErrorTypes;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Who may use which part of the global directory, with the real method security of the controller,
 * and the problem a refused role gets: an administrator names people but does not browse.
 */
class GlobalDirectoryAccessTest {

    private static final UUID ME = UUID.randomUUID();

    private final GlobalDirectoryService service = mock(GlobalDirectoryService.class);

    private AnnotationConfigApplicationContext context;

    private GlobalDirectoryController controller;

    @BeforeEach
    void startContext() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(GlobalDirectoryService.class, () -> service);
        context.register(MethodSecurity.class, GlobalDirectoryController.class);
        context.refresh();
        controller = context.getBean(GlobalDirectoryController.class);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        context.close();
    }

    @Test
    void anAdminNamesPeople() {
        final List<DirectoryNameResponse> named = List.of(
                new DirectoryNameResponse(UUID.randomUUID(), "Ana", "Gómez", "Ana Gómez", "STUDENT"));
        when(service.names(any())).thenReturn(named);
        signIn("ADMIN");

        assertSame(named, controller.names(ME, List.of(named.get(0).userId())));
    }

    @Test
    void aGestorNamesPeopleToo() {
        when(service.names(any())).thenReturn(List.of());
        signIn("GESTOR");

        assertEquals(List.of(), controller.names(ME, List.of(UUID.randomUUID())));
    }

    @Test
    void anAdminDoesNotBrowseTheListOrTheChips() {
        signIn("ADMIN");

        assertThrows(AccessDeniedException.class, () -> controller.list(ME, "all", null, null, 0, 20));
        assertThrows(AccessDeniedException.class, () -> controller.courses(ME));
        verify(service, never()).list(any(), any(), any(), anyInt(), anyInt());
        verify(service, never()).courses(any());
    }

    @Test
    void studentsAndProfessorsBrowse() {
        when(service.courses(ME)).thenReturn(List.of());
        for (final String role : GlobalDirectoryController.PARTICIPANT_ROLES) {
            signIn(role);
            assertEquals(List.of(), controller.courses(ME), role);
        }
    }

    @Test
    void aRefusedRoleIsToldWhy() {
        signIn("ADMIN");
        final MockHttpServletRequest request = new MockHttpServletRequest("GET",
                "/api/notifications/chat/directory");

        final ResponseEntity<ProblemDetail> response = new GlobalDirectoryExceptionHandler().notAParticipant(request);

        assertEquals(403, response.getStatusCode().value());
        final ProblemDetail problem = response.getBody();
        assertEquals(ErrorTypes.ACCESS_DENIED, problem.getType());
        assertEquals("Access denied", problem.getTitle());
        assertEquals(GlobalDirectoryExceptionHandler.PARTICIPANTS_ONLY_DETAIL, problem.getDetail());
        assertFalse(problem.getDetail().contains("/"), "the detail must not point at a route");
        final Map<String, Object> properties = problem.getProperties();
        assertEquals("NOTIFICATIONS_CHAT_DIRECTORY_PARTICIPANTS_ONLY", properties.get("code"));
        assertEquals(Map.of("allowedRoles", List.of("STUDENT", "PROFESSOR")), properties.get("params"));
        assertEquals("FORBIDDEN", properties.get("reason"));
    }

    @Test
    void withoutIdentityItStaysTheUsual401() {
        final ResponseEntity<ProblemDetail> response = new GlobalDirectoryExceptionHandler()
                .notAParticipant(new MockHttpServletRequest("GET", "/api/notifications/chat/directory"));

        assertEquals(401, response.getStatusCode().value());
        assertEquals("UNAUTHENTICATED", response.getBody().getProperties().get("code"));
    }

    private static void signIn(final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                ME.toString(), null, AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    /** Only the method security the controller relies on. */
    @Configuration
    @EnableMethodSecurity
    static class MethodSecurity {
    }
}
