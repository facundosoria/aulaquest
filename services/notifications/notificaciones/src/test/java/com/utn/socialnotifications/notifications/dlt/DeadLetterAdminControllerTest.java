package com.utn.socialnotifications.notifications.dlt;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class DeadLetterAdminControllerTest {

    private static final String BASE = "/api/notifications/admin/dlt";

    private final DeadLetterAuditService auditService = mock(DeadLetterAuditService.class);

    private final MockMvc mvc = WireMockMvc.standalone(securedController(auditService))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                    new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();

    private static DeadLetterAdminController securedController(final DeadLetterAuditService service) {
        ProxyFactory factory = new ProxyFactory(new DeadLetterAdminController(service));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (DeadLetterAdminController) factory.getProxy();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void adminCanListDeadLetterEvents() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        UUID id = UUID.randomUUID();
        DeadLetterEventRecord record = new DeadLetterEventRecord(
                id, "courses.events", 0, 10L, "key-1", "{}", "IllegalArgumentException",
                "Malformed", Instant.now(), true, false, null
        );
        when(auditService.listEvents(null, null, null)).thenReturn(List.of(record));

        mvc.perform(get(BASE + "/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].topic").value("courses.events"))
                .andExpect(jsonPath("$[0].fatal").value(true));
    }

    @Test
    void nonAdminIsForbidden() throws Exception {
        authenticateAs("student-1", "ROLE_STUDENT");

        mvc.perform(get(BASE + "/events")).andExpect(status().isForbidden());
    }

    @Test
    void adminCanFetchSummary() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        when(auditService.getSummary()).thenReturn(new DeadLetterSummaryResponse(10, 3, 7, 2));

        mvc.perform(get(BASE + "/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_events").value(10))
                .andExpect(jsonPath("$.fatal_count").value(3))
                .andExpect(jsonPath("$.transient_count").value(7))
                .andExpect(jsonPath("$.reprocessed_count").value(2));
    }

    @Test
    void adminCanReplaySingleEvent() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        UUID id = UUID.randomUUID();
        when(auditService.replay(id)).thenReturn(new DeadLetterReplayResponse(id, "courses.events", true, "Dispatched"));

        mvc.perform(post(BASE + "/events/" + id + "/replay"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event_id").value(id.toString()))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Dispatched"));
    }

    @Test
    void replayingNonexistentEventReturnsNotFound() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        UUID id = UUID.randomUUID();
        when(auditService.replay(id)).thenReturn(new DeadLetterReplayResponse(id, null, false, "Record not found"));

        mvc.perform(post(BASE + "/events/" + id + "/replay"))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminCanReplayAllEvents() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        when(auditService.replayAll(any())).thenReturn(List.of(
                new DeadLetterReplayResponse(id1, "topic.a", true, "Dispatched"),
                new DeadLetterReplayResponse(id2, "topic.a", true, "Dispatched")
        ));

        mvc.perform(post(BASE + "/replay-all?topic=topic.a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].success").value(true));
    }

    private static void authenticateAs(final String subjectId, final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", UUID.nameUUIDFromBytes(subjectId.getBytes(StandardCharsets.UTF_8)).toString()), null, List.of(new SimpleGrantedAuthority(role))));
    }

    @RestControllerAdvice
    static final class AccessDeniedAdvice {
        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> denied() {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            boolean anonymous = authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken;
            return ResponseEntity.status(anonymous ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN).build();
        }
    }
}
