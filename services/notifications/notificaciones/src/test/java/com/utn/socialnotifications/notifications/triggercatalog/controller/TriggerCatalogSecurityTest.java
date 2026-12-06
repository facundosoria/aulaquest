package com.utn.socialnotifications.notifications.triggercatalog.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.security.GatewayIdentityFilter;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.ExceptionTranslationFilter;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.test.web.servlet.MockMvc;

class TriggerCatalogSecurityTest {

    private static final String BODY = """
            {"trigger_id":"NUEVO_DESAFIO_PUBLICA_1","trigger_name":"Nuevo desafio publica",
             "template_id":"TPL_APROBADA","reason":"Porque si"}""";

    private final TriggerCatalogService service = mock(TriggerCatalogService.class);
    private final MockMvc mvc = securedMvc();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsAnonymousCallAsUnauthorized() throws Exception {
        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsUserPrincipalAsForbidden() throws Exception {
        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "8f9c2a1e-0000-4000-8000-000000000002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void refusesServicePrincipalWithLegacyAdminScope() throws Exception {
        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "notif-ms")
                        .header(IdentityHeaders.SERVICE_SCOPES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsOrganizationAdminFromGlobalTriggerCatalog() throws Exception {
        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "8f9c2a1e-0000-4000-8000-000000000002")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID,
                                Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());
    }

    private TriggerCatalogCacheEntry entry() {
        return new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, "notif-ms", Instant.parse("2026-09-24T19:10:30Z"));
    }

    private MockMvc securedMvc() {
        ExceptionTranslationFilter translation = new ExceptionTranslationFilter(
                (request, response, exception) -> response.setStatus(401), new NullRequestCache());
        translation.setAccessDeniedHandler((request, response, exception) -> response.setStatus(403));
        ProxyFactory factory = new ProxyFactory(new TriggerCatalogController(service));
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        TriggerCatalogController proxy = (TriggerCatalogController) factory.getProxy();
        return WireMockMvc.standalone(proxy)
                .addPlaceholderValue("app.api.private-path", "/api/notifications")
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                        new GlobalExceptionHandler())
                .addFilters(new GatewayIdentityFilter(), new AnonymousAuthenticationFilter("anonymous"), translation)
                .build();
    }
}
