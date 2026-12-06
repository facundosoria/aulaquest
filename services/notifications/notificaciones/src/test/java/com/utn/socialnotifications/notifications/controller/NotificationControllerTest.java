package com.utn.socialnotifications.notifications.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.service.NotificationService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import com.utn.socialnotifications.support.WireMockMvc;

class NotificationControllerTest {

    private final NotificationService service = mock(NotificationService.class);
    private final MockMvc mvc = WireMockMvc.standalone(securedController(service))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver(),
                    new PageableHandlerMethodArgumentResolver())
            .build();
    private static final UUID ORG = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private final UUID notificationId = UUID.randomUUID();
    private final UUID recipientId = UUID.randomUUID();

    private static NotificationController securedController(final NotificationService service) {
        ProxyFactory factory = new ProxyFactory(new NotificationController(service));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (NotificationController) factory.getProxy();
    }

    private void authenticateAs(final GatewayPrincipal principal) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsUnreadNotificationsAsAPageWithTotals() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));
        Notification notification = NotificationFixtures.notification(notificationId, UUID.randomUUID(), "CHALLENGE_RESOLVED",
                recipientId, new NotificationContent("CHALLENGE_RESOLVED", "{}", "{}"), false, Instant.now());
        when(service.listUnread(eq(recipientId), eq(ORG), any(Pageable.class))).thenAnswer(invocation ->
                new PageImpl<>(List.of(notification), invocation.getArgument(2, Pageable.class), 41));

        mvc.perform(get("/api/notifications/system/unread").header("X-Organization-Id", ORG.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.total_elements").value(41))
                .andExpect(jsonPath("$.page.total_pages").value(3));

        verify(service).listUnread(eq(recipientId), eq(ORG), argThat(pageable ->
                pageable.getPageNumber() == 0 && pageable.getPageSize() == 20));
    }

    @Test
    void unreadListTakesThePageAndSizeOfTheRequest() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));
        when(service.listUnread(eq(recipientId), eq(ORG), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.<Notification>of()));

        mvc.perform(get("/api/notifications/system/unread").param("page", "2").param("size", "10")
                        .header("X-Organization-Id", ORG.toString()))
                .andExpect(status().isOk());

        verify(service).listUnread(eq(recipientId), eq(ORG), argThat(pageable ->
                pageable.getPageNumber() == 2 && pageable.getPageSize() == 10));
    }

    @Test
    void listsNotificationHistory() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));
        when(service.listHistory(eq(recipientId), eq(ORG), any(Pageable.class))).thenReturn(new PageImpl<>(List.<Notification>of()));

        mvc.perform(get("/api/notifications/system").header("X-Organization-Id", ORG.toString()))
                .andExpect(status().isOk());

        verify(service).listHistory(eq(recipientId), eq(ORG), any(Pageable.class));
    }

    @Test
    void defaultHistoryOrderIsNewestFirst() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));
        when(service.listHistory(eq(recipientId), eq(ORG), any(Pageable.class))).thenReturn(new PageImpl<>(List.<Notification>of()));

        mvc.perform(get("/api/notifications/system").header("X-Organization-Id", ORG.toString()))
                .andExpect(status().isOk());

        verify(service).listHistory(eq(recipientId), eq(ORG), argThat(pageable ->
                pageable.getSort().getOrderFor("createdAt") != null
                        && pageable.getSort().getOrderFor("createdAt").isDescending()));
    }

    @Test
    void marksNotificationAsRead() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));

        mvc.perform(post("/api/notifications/system/" + notificationId + "/read")
                        .header("X-Organization-Id", ORG.toString()))
                .andExpect(status().isNoContent());

        verify(service).markRead(notificationId, recipientId, ORG);
    }

    @Test
    void answersNotFoundWithoutOrganizationContextInsteadOfFallingBackToTup() throws Exception {
        authenticateAs(new GatewayPrincipal("user", recipientId.toString()));

        mvc.perform(get("/api/notifications/system/unread")).andExpect(status().isNotFound());
        mvc.perform(get("/api/notifications/system")).andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/system/" + notificationId + "/read")).andExpect(status().isNotFound());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnUnread() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(get("/api/notifications/system/unread"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnHistory() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(get("/api/notifications/system"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnMarkRead() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(post("/api/notifications/system/" + notificationId + "/read"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @RestControllerAdvice
    static final class AccessDeniedAdvice {

        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> denied() {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }
}
