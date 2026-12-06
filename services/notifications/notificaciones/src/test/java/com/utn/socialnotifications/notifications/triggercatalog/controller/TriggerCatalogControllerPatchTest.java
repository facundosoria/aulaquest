package com.utn.socialnotifications.notifications.triggercatalog.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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

class TriggerCatalogControllerPatchTest {

    private static final String TRIGGER_PATH = "/api/notifications/admin/notification-triggers/NUEVO_DESAFIO_PUBLICA_1";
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
    void reassignsTemplateAndReturnsUpdatedTrigger() throws Exception {
        TriggerCatalogCacheEntry entry = entry("TPL_BORRADOR", TriggerStatus.ACTIVO);
        when(service.update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Cambia la plantilla",
                "TPL_BORRADOR", null)).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cambia la plantilla\",\"template_id\":\"TPL_BORRADOR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trigger_id").value("NUEVO_DESAFIO_PUBLICA_1"))
                .andExpect(jsonPath("$.template_id").value("TPL_BORRADOR"))
                .andExpect(jsonPath("$.status").value("ACTIVO"))
                .andExpect(jsonPath("$.system_required").value(false));

        verify(service).update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Cambia la plantilla",
                "TPL_BORRADOR", null);
    }

    @Test
    void retainsSystemRequiredTrueOnUpdate() throws Exception {
        TriggerCatalogCacheEntry entry = new TriggerCatalogCacheEntry(
                "SECURITY_PASSWORD_CHANGED", "Seguridad contraseña", "TPL_SEC_V2",
                TriggerStatus.ACTIVO, TriggerChannel.IN_APP, true, ADMIN_ID,
                Instant.parse("2026-09-24T19:10:30Z"));
        when(service.update("SECURITY_PASSWORD_CHANGED", ADMIN_ID, "Actualiza plantilla",
                "TPL_SEC_V2", null)).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(patch("/api/notifications/admin/notification-triggers/SECURITY_PASSWORD_CHANGED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Actualiza plantilla\",\"template_id\":\"TPL_SEC_V2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trigger_id").value("SECURITY_PASSWORD_CHANGED"))
                .andExpect(jsonPath("$.system_required").value(true));

        verify(service).update("SECURITY_PASSWORD_CHANGED", ADMIN_ID, "Actualiza plantilla",
                "TPL_SEC_V2", null);
    }

    @Test
    void flipsStatusWithoutChangingTemplate() throws Exception {
        TriggerCatalogCacheEntry entry = entry("TPL_APROBADA", TriggerStatus.INACTIVO);
        when(service.update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Desactiva el trigger",
                null, TriggerStatus.INACTIVO)).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Desactiva el trigger\",\"status\":\"INACTIVO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVO"));

        verify(service).update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Desactiva el trigger",
                null, TriggerStatus.INACTIVO);
    }

    @Test
    void returnsNotFoundForUnknownTrigger() throws Exception {
        doThrow(ApiException.triggerNotFound()).when(service).update(
                "NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Reasigna", "TPL_BORRADOR", null);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Reasigna\",\"template_id\":\"TPL_BORRADOR\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsBadRequestWhenNothingChanges() throws Exception {
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Sin cambios\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsBadRequestWhenReasonIsMissing() throws Exception {
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"template_id\":\"TPL_BORRADOR\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returnsUnprocessableWhenTemplateReferenceIsNotAvailable() throws Exception {
        doThrow(ApiException.invalidTemplateReference()).when(service).update(
                "NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Reasigna", "TPL_BORRADOR", null);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Reasigna\",\"template_id\":\"TPL_BORRADOR\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void returnsConflictWhenTriggerWasModifiedConcurrently() throws Exception {
        doThrow(ApiException.triggerConcurrentlyModified()).when(service).update(
                "NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Reasigna", "TPL_BORRADOR", null);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Reasigna\",\"template_id\":\"TPL_BORRADOR\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void ignoresChannelInRequestBody() throws Exception {
        TriggerCatalogCacheEntry entry = entry("TPL_BORRADOR", TriggerStatus.ACTIVO);
        when(service.update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Reasigna",
                "TPL_BORRADOR", null)).thenReturn(entry);
        authenticateAsAdmin();

        mvc.perform(patch(TRIGGER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Reasigna","template_id":"TPL_BORRADOR","channel":"IN_APP"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value("IN_APP"));

        verify(service).update("NUEVO_DESAFIO_PUBLICA_1", ADMIN_ID, "Reasigna",
                "TPL_BORRADOR", null);
    }

    private TriggerCatalogCacheEntry entry(final String templateId, final TriggerStatus status) {
        return new TriggerCatalogCacheEntry(
                "NUEVO_DESAFIO_PUBLICA_1", "Nuevo desafio publica", templateId,
                status, TriggerChannel.IN_APP, ADMIN_ID, Instant.parse("2026-09-24T19:10:30Z"));
    }

    private void authenticateAsAdmin() {
        GatewayPrincipal principal = new GatewayPrincipal("user", ADMIN_ID);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
