package com.utn.socialnotifications.notifications.retention;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import java.util.List;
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

class NotificationRetentionAdminControllerTest {

    private static final String BASE = "/api/notifications/admin/retention";

    private final UserNotificationRetentionJob job = mock(UserNotificationRetentionJob.class);
    private final NotificationRetentionProperties properties = new NotificationRetentionProperties(true, 90);

    private final MockMvc mvc = WireMockMvc.standalone(securedController(job, properties))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .build();

    private static NotificationRetentionAdminController securedController(
            final UserNotificationRetentionJob retentionJob, final NotificationRetentionProperties props) {
        ProxyFactory factory = new ProxyFactory(new NotificationRetentionAdminController(retentionJob, props));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (NotificationRetentionAdminController) factory.getProxy();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void adminCanFetchStatus() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");

        mvc.perform(get(BASE + "/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.retention_days").value(90));
    }

    @Test
    void nonAdminIsForbidden() throws Exception {
        authenticateAs("student-1", "ROLE_STUDENT");

        mvc.perform(get(BASE + "/status")).andExpect(status().isForbidden());
    }

    @Test
    void adminCanTriggerPurge() throws Exception {
        authenticateAs("admin-1", "ROLE_ADMIN");
        Instant cutoff = Instant.parse("2026-07-24T12:00:00Z");
        Instant now = Instant.parse("2026-10-24T12:00:00Z");
        when(job.purgeExpiredNotifications()).thenReturn(new NotificationPurgeResponse(42, cutoff, now));

        mvc.perform(post(BASE + "/purge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purged_count").value(42));

        verify(job).purgeExpiredNotifications();
    }

    private static void authenticateAs(final String subjectId, final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", subjectId), null, List.of(new SimpleGrantedAuthority(role))));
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
