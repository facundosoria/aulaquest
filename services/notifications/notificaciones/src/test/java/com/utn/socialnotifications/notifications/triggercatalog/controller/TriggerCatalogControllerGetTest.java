package com.utn.socialnotifications.notifications.triggercatalog.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.triggercatalog.cache.TriggerCatalogCacheEntry;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerChannel;
import com.utn.socialnotifications.notifications.triggercatalog.model.TriggerStatus;
import com.utn.socialnotifications.notifications.triggercatalog.service.TriggerCatalogService;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

class TriggerCatalogControllerGetTest {

    private static final String ADMIN_ID = "22222222-2222-4222-8222-222222222222";

    private final TriggerCatalogService service = mock(TriggerCatalogService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new TriggerCatalogController(service,
                    new GlobalOrganizationScopeGuard(List.of(UUID.fromString(ADMIN_ID)))))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new GlobalExceptionHandler())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();

    @BeforeEach
    void authenticateAsAdmin() {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", ADMIN_ID), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsTriggersWithEntryFields() throws Exception {
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, ADMIN_ID, Instant.parse("2026-09-24T19:10:30Z"));
        when(service.list()).thenReturn(List.of(entry));

        mvc.perform(get("/api/notifications/admin/notification-triggers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].trigger_id").value("NUEVO_DESAFIO_PUBLICA_1"))
                .andExpect(jsonPath("$[0].trigger_name").value("Nuevo desafio publica"))
                .andExpect(jsonPath("$[0].template_id").value("TPL_APROBADA"))
                .andExpect(jsonPath("$[0].status").value("ACTIVO"))
                .andExpect(jsonPath("$[0].channel").value("IN_APP"))
                .andExpect(jsonPath("$[0].system_required").value(false))
                .andExpect(jsonPath("$[0].updated_by_admin_id").value(ADMIN_ID))
                .andExpect(jsonPath("$[0].updated_at").value("2026-09-24T19:10:30Z"));
    }

    @Test
    void listsTriggersExposingSystemRequiredForMandatoryAndStandardTriggers() throws Exception {
        TriggerCatalogCacheEntry protectedTrigger = new TriggerCatalogCacheEntry(
                "SECURITY_PASSWORD_CHANGED", "Cambio de contraseña", "TPL_SEC_PASS",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, true, ADMIN_ID, Instant.parse("2026-09-24T19:10:30Z"));
        TriggerCatalogCacheEntry standardTrigger = new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", "TPL_APROBADA",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, false, ADMIN_ID, Instant.parse("2026-09-24T19:15:00Z"));
        when(service.list()).thenReturn(List.of(protectedTrigger, standardTrigger));

        mvc.perform(get("/api/notifications/admin/notification-triggers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].trigger_id").value("SECURITY_PASSWORD_CHANGED"))
                .andExpect(jsonPath("$[0].system_required").value(true))
                .andExpect(jsonPath("$[1].trigger_id").value("NUEVO_DESAFIO_PUBLICA_1"))
                .andExpect(jsonPath("$[1].system_required").value(false));
    }

    @Test
    void returnsEmptyArrayWhenNoTriggers() throws Exception {
        when(service.list()).thenReturn(List.of());

        mvc.perform(get("/api/notifications/admin/notification-triggers"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }
}
