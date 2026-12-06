package com.utn.socialnotifications.notifications.triggercatalog.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import com.utn.socialnotifications.support.WireMockMvc;

class TriggerCatalogControllerPostTest {

    private static final String BODY = """
            {"trigger_id":"NUEVO_DESAFIO_PUBLICA_1","trigger_name":"Nuevo desafio publica",
             "template_id":"TPL_APROBADA","reason":"Porque si"}""";
    private static final String ADMIN_ID = "22222222-2222-4222-8222-222222222222";

    private final TriggerCatalogService service = mock(TriggerCatalogService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new TriggerCatalogController(service,
                    new GlobalOrganizationScopeGuard(List.of(UUID.fromString(ADMIN_ID)))))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createsTriggerAndReturnsLocationAndBody() throws Exception {
        Instant updatedAt = Instant.parse("2026-09-24T19:10:30Z");
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, ADMIN_ID, updatedAt);
        when(service.create("NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                ADMIN_ID, "Porque si")).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/notifications/admin/notification-triggers/NUEVO_DESAFIO_PUBLICA_1"))
                .andExpect(jsonPath("$.trigger_id").value("NUEVO_DESAFIO_PUBLICA_1"))
                .andExpect(jsonPath("$.trigger_name").value("Nuevo desafio publica"))
                .andExpect(jsonPath("$.template_id").value("TPL_APROBADA"))
                .andExpect(jsonPath("$.status").value("ACTIVO"))
                .andExpect(jsonPath("$.channel").value("IN_APP"))
                .andExpect(jsonPath("$.system_required").value(false))
                .andExpect(jsonPath("$.updated_by_admin_id").value(ADMIN_ID))
                .andExpect(jsonPath("$.updated_at").value("2026-09-24T19:10:30Z"));

        verify(service).create("NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                ADMIN_ID, "Porque si");
    }

    @Test
    void createsProtectedTriggerAndReturnsSystemRequiredTrue() throws Exception {
        Instant updatedAt = Instant.parse("2026-09-24T19:10:30Z");
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                "SECURITY_PASSWORD_CHANGED", "Seguridad contraseña", "TPL_SEC",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, true, ADMIN_ID, updatedAt);
        when(service.create("SECURITY_PASSWORD_CHANGED", "Seguridad contraseña", "TPL_SEC",
                ADMIN_ID, "Alta seguridad")).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"trigger_id":"SECURITY_PASSWORD_CHANGED","trigger_name":"Seguridad contraseña",
                                 "template_id":"TPL_SEC","reason":"Alta seguridad"}"""))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/notifications/admin/notification-triggers/SECURITY_PASSWORD_CHANGED"))
                .andExpect(jsonPath("$.trigger_id").value("SECURITY_PASSWORD_CHANGED"))
                .andExpect(jsonPath("$.system_required").value(true));
    }

    @Test
    void returnsBadRequestWhenRequiredFieldsAreMissing() throws Exception {
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsBadRequestWhenTriggerIdViolatesCharset() throws Exception {
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"trigger_id":"desafio-publica","trigger_name":"Nuevo desafio publica",
                                 "template_id":"TPL_APROBADA","reason":"Porque si"}"""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsConflictWhenTriggerAlreadyExists() throws Exception {
        doThrow(ApiException.triggerAlreadyExists()).when(service).create(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA", ADMIN_ID, "Porque si");
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void returnsUnprocessableWhenTemplateReferenceIsNotAvailable() throws Exception {
        doThrow(ApiException.invalidTemplateReference()).when(service).create(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA", ADMIN_ID, "Porque si");
        authenticateAsAdmin();

        mvc.perform(post("/api/notifications/admin/notification-triggers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnprocessableEntity());
    }

    private void authenticateAsAdmin() {
        GatewayPrincipal principal = new GatewayPrincipal("user", ADMIN_ID);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
