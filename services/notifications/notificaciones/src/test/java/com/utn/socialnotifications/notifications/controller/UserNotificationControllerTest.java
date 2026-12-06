package com.utn.socialnotifications.notifications.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.dto.UserNotificationsResponse;
import com.utn.socialnotifications.notifications.filter.CategorySummary;
import com.utn.socialnotifications.notifications.filter.NotificationCategorySummaryService;
import com.utn.socialnotifications.notifications.filter.NotificationFilter;
import com.utn.socialnotifications.notifications.filter.NotificationFilterParser;
import com.utn.socialnotifications.notifications.filter.NotificationFilterProperties;
import com.utn.socialnotifications.notifications.filter.SearchTerm;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.WireMockMvc;

/**
 * Exercises {@link UserNotificationController} with its {@code @PreAuthorize} actually enforced,
 * the same way {@link NotificationControllerTest} does for the legacy bell: the controller is
 * wrapped in a {@link ProxyFactory} carrying the real Spring Security method-security advisor, so
 * an anonymous or wrong-typed caller is rejected before the mocked service is ever invoked.
 */
class UserNotificationControllerTest {

    private final UserNotificationService service = mock(UserNotificationService.class);
    private final NotificationStreamRegistry registry = mock(NotificationStreamRegistry.class);
    private final NotificationCategorySummaryService summaries = mock(NotificationCategorySummaryService.class);
    private final MockMvc mvc = WireMockMvc.standalone(securedController(service, registry, summaries))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .build();
    private final UUID userId = UUID.randomUUID();
    private final UUID organizationId = Organizations.ORG_A;

    private static UserNotificationController securedController(final UserNotificationService service,
                                                                  final NotificationStreamRegistry registry,
                                                                  final NotificationCategorySummaryService summaries) {
        ProxyFactory factory = new ProxyFactory(new UserNotificationController(service, registry,
                new NotificationFilterParser(new NotificationFilterProperties(ZoneId.of("America/Argentina/Buenos_Aires"))),
                summaries));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (UserNotificationController) factory.getProxy();
    }

    private void authenticateAs(final GatewayPrincipal principal) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    /** Mirrors what {@code AnonymousAuthenticationFilter} sets for a request with no gateway identity headers. */
    private void authenticateAsAnonymous() {
        SecurityContextHolder.getContext().setAuthentication(
                new AnonymousAuthenticationToken("key", "anonymousUser",
                        List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsUnreadCountForTheAuthenticatedUser() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.unreadCount(userId, organizationId)).thenReturn(3L);

        mvc.perform(get("/api/notifications/unread-count")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));
    }

    @Test
    void listsRecentNotificationsWithDefaultPageAndSize() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.listRecent(userId, organizationId, null, null, NotificationFilter.none()))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 20, 2L, 1, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.total_pages").value(1))
                .andExpect(jsonPath("$.has_next").value(false));

        verify(service).listRecent(userId, organizationId, null, null, NotificationFilter.none());
    }

    @Test
    void forwardsRequestedPageAndSize() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.listRecent(userId, organizationId, 2, 10, NotificationFilter.none()))
                .thenReturn(new UserNotificationsResponse(List.of(), 2, 10, 30L, 3, true));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("page", "2")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total_pages").value(3))
                .andExpect(jsonPath("$.has_next").value(true));

        verify(service).listRecent(userId, organizationId, 2, 10, NotificationFilter.none());
    }

    @Test
    void acceptsLimitAsABackwardCompatibleAliasOfSize() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.listRecent(userId, organizationId, null, 15, NotificationFilter.none()))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 15, 15L, 1, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()).param("limit", "15"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, 15, NotificationFilter.none());
    }

    @Test
    void forwardsCategoryUnreadAndDateFilters() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        NotificationFilter expected = new NotificationFilter(Set.of("CHAT", "MARKET"), true,
                Instant.parse("2026-10-01T03:00:00Z"), Instant.parse("2026-10-16T03:00:00Z"), List.of());
        when(service.listRecent(userId, organizationId, null, null, expected))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 20, 0L, 0, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("categories", "CHAT,MARKET")
                        .param("unreadOnly", "true")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-15"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, null, expected);
    }

    @Test
    void forwardsSingleCategoryParameter() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        NotificationFilter expected = new NotificationFilter(Set.of("CHALLENGES"), false, null, null, List.of());
        when(service.listRecent(userId, organizationId, null, null, expected))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 20, 0L, 0, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("category", "CHALLENGES"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, null, expected);
    }

    @Test
    void forwardsTheBellTabAsIs() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        NotificationFilter expected = new NotificationFilter(Set.of("MENSAJES"), false, null, null, List.of());
        when(service.listRecent(userId, organizationId, null, null, expected))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 20, 0L, 0, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("category", "MENSAJES"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, null, expected);
    }

    @Test
    void rejectsUnknownCategoryParameter() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("category", "OTRA"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void forwardsTheSearchText() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        NotificationFilter expected = new NotificationFilter(Set.of(), false, null, null,
                List.of(SearchTerm.text("subasta")));
        when(service.listRecent(userId, organizationId, null, null, expected))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 20, 0L, 0, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()).param("q", "Subasta"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, null, expected);
    }

    @Test
    void rejectsAMalformedDateFilter() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()).param("from", "15/10/2026"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsALowercaseCategory() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()).param("categories", "chat"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void listsTradeNotificationsWithUnreadFilter() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.listTrades(userId, organizationId, 1, 10, true))
                .thenReturn(new UserNotificationsResponse(List.of(), 1, 10, 12L, 2, true));

        mvc.perform(get("/api/notifications/trades")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString())
                        .param("page", "1")
                        .param("size", "10")
                        .param("unreadOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.total").value(12))
                .andExpect(jsonPath("$.has_next").value(true));

        verify(service).listTrades(userId, organizationId, 1, 10, true);
    }

    @Test
    void sizeTakesPrecedenceOverLimitWhenBothArePresent() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(service.listRecent(userId, organizationId, null, 10, NotificationFilter.none()))
                .thenReturn(new UserNotificationsResponse(List.of(), 0, 10, 0L, 0, false));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()).param("size", "10").param("limit", "40"))
                .andExpect(status().isOk());

        verify(service).listRecent(userId, organizationId, null, 10, NotificationFilter.none());
    }

    @Test
    void marksSingleNotificationAsRead() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        UUID notificationId = UUID.randomUUID();

        mvc.perform(patch("/api/notifications/{id}/read", notificationId)
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isNoContent());

        verify(service).markAsRead(userId, organizationId, notificationId);
    }

    @Test
    void marksAllNotificationsAsRead() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(post("/api/notifications/read-all")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isNoContent());

        verify(service).markAllAsRead(userId, organizationId);
    }

    @Test
    void returnsNotFoundWhenMarkingAMissingNotification() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        UUID notificationId = UUID.randomUUID();
        doThrow(ApiException.userNotificationNotFound()).when(service).markAsRead(userId, organizationId, notificationId);

        mvc.perform(patch("/api/notifications/{id}/read", notificationId)
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsNotFoundWhenMarkingAnotherUsersNotification() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        UUID notificationId = UUID.randomUUID();
        doThrow(ApiException.userNotificationNotFound()).when(service).markAsRead(userId, organizationId, notificationId);

        mvc.perform(patch("/api/notifications/{id}/read", notificationId)
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isNotFound());

        verify(service).markAsRead(userId, organizationId, notificationId);
        verifyNoMoreInteractions(service);
    }

    @Test
    void opensTheStreamForTheAuthenticatedUser() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(registry.subscribe(organizationId, userId)).thenReturn(new SseEmitter());

        mvc.perform(get("/api/notifications/stream")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk());

        verify(registry).subscribe(organizationId, userId);
    }

    @Test
    void rejectsOpeningTheStreamWithoutOrganizationContext() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(get("/api/notifications/stream"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(registry);
    }

    @Test
    void everyBellEndpointAnswersNotFoundWithoutOrganizationContextInsteadOfFallingBackToTup() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));

        mvc.perform(get("/api/notifications/unread-count")).andExpect(status().isNotFound());
        mvc.perform(get("/api/notifications")).andExpect(status().isNotFound());
        mvc.perform(get("/api/notifications/categories")).andExpect(status().isNotFound());
        mvc.perform(get("/api/notifications/trades")).andExpect(status().isNotFound());
        mvc.perform(patch("/api/notifications/{id}/read", UUID.randomUUID())).andExpect(status().isNotFound());
        mvc.perform(post("/api/notifications/read-all")).andExpect(status().isNotFound());

        verifyNoInteractions(service, summaries, registry);
    }

    @Test
    void listsTheCallersCategoriesWithTotalsInFilterOrder() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(summaries.summarize(userId, organizationId)).thenReturn(List.of(
                new CategorySummary("CHAT", "Chat", 10, 4L, 1L),
                new CategorySummary("OTHER", "Otros", 999, 2L, 0L)));

        mvc.perform(get("/api/notifications/categories")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories.length()").value(2))
                .andExpect(jsonPath("$.categories[0].code").value("CHAT"))
                .andExpect(jsonPath("$.categories[0].default_label").value("Chat"))
                .andExpect(jsonPath("$.categories[0].sort_order").value(10))
                .andExpect(jsonPath("$.categories[0].total").value(4))
                .andExpect(jsonPath("$.categories[0].unread").value(1))
                .andExpect(jsonPath("$.categories[1].code").value("OTHER"));

        verify(summaries).summarize(userId, organizationId);
    }

    @Test
    void listsNoCategoriesForACallerWithoutNotifications() throws Exception {
        authenticateAs(new GatewayPrincipal("user", userId.toString()));
        when(summaries.summarize(userId, organizationId)).thenReturn(List.of());

        mvc.perform(get("/api/notifications/categories")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categories").isEmpty());
    }

    @Test
    void rejectsCategoriesWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(get("/api/notifications/categories")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(summaries);
    }

    @Test
    void rejectsUnreadCountWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(get("/api/notifications/unread-count")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsHistoryWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsTheStreamWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(get("/api/notifications/stream")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(registry);
    }

    @Test
    void rejectsMarkAsReadWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(patch("/api/notifications/{id}/read", UUID.randomUUID())
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsMarkAllAsReadWhenNoIdentityIsPresent() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(post("/api/notifications/read-all")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnUnreadCount() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(get("/api/notifications/unread-count")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnHistory() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(get("/api/notifications")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnStream() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(get("/api/notifications/stream")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(registry);
    }

    @Test
    void rejectsServicePrincipalOnMarkAsRead() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(patch("/api/notifications/{id}/read", UUID.randomUUID())
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsServicePrincipalOnMarkAllAsRead() throws Exception {
        authenticateAs(new GatewayPrincipal("service", "ms-1"));

        mvc.perform(post("/api/notifications/read-all")
                        .header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    /**
     * Reproduces {@code SecurityConfig.accessDenied()}: an anonymous caller gets 401, a real but
     * wrong-typed principal gets 403. Standalone MockMvc does not run the full filter chain, so
     * this advice takes over the same decision the production {@code AccessDeniedHandler} makes.
     */
    @RestControllerAdvice
    static final class AccessDeniedAdvice {

        @ExceptionHandler(AccessDeniedException.class)
        ResponseEntity<Void> denied() {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            boolean anonymous = authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken;
            HttpStatus status = anonymous ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            return ResponseEntity.status(status).build();
        }
    }
}
