package com.utn.socialnotifications.notifications.templates.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.notifications.templates.dto.NotificationTemplateResponse;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.service.AdminIdentityResolver;
import com.utn.socialnotifications.notifications.templates.service.NotificationTemplateAdminService;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationError;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationException;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationResult;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class NotificationTemplateAdminControllerTest {

    private static final String EVENT = "DESAFIO_RECORDATORIO_24H";
    private static final String ADMIN_ID = "8f9c2a1e-0000-4000-8000-000000000001";

    private final NotificationTemplateAdminService service = mock(NotificationTemplateAdminService.class);
    private final MockMvc mvc = WireMockMvc.standalone(securedController())
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                    new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
            .build();

    private NotificationTemplateAdminController securedController() {
        ProxyFactory factory = new ProxyFactory(new NotificationTemplateAdminController(service,
                new AdminIdentityResolver(), new GlobalOrganizationScopeGuard(List.of(UUID.fromString(ADMIN_ID)))));
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (NotificationTemplateAdminController) factory.getProxy();
    }

    private static MockHttpServletRequestBuilder asAdmin(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, ADMIN_ID)
                .header(IdentityHeaders.USER_ROLES, "ADMIN");
    }

    private static NotificationTemplateResponse response(final TemplateStatus status, final int version) {
        return new NotificationTemplateResponse("TPL_A", EVENT, "Título", "Hola {{nombre_usuario}}",
                List.of("nombre_usuario"), Map.of(), Map.of(), version, status, "admin-1", Instant.now());
    }

    private static String createBody(final String templateId) {
        return "{\"template_id\":\"" + templateId + "\",\"event_type\":\"" + EVENT + "\","
                + "\"title_template\":\"Título\",\"body_template\":\"Hola {{nombre_usuario}}\","
                + "\"required_variables\":[\"nombre_usuario\"],\"fallback_values\":{},\"variable_types\":{}}";
    }

    @Test
    void createReturnsCreatedDraft() throws Exception {
        when(service.create(any(), any())).thenReturn(response(TemplateStatus.BORRADOR, 1));

        mvc.perform(asAdmin(post("/api/notifications/admin/notification-templates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("TPL_A")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.template_id").value("TPL_A"))
                .andExpect(jsonPath("$.status").value(TemplateStatus.BORRADOR.name()))
                .andExpect(jsonPath("$.version").value(1));

        verify(service).create(any(), any());
    }

    @Test
    void createWithoutTemplateIdReturnsBadRequest() throws Exception {
        String body = "{\"event_type\":\"" + EVENT + "\",\"title_template\":\"Título\","
                + "\"body_template\":\"Hola {{nombre_usuario}}\"}";

        mvc.perform(asAdmin(post("/api/notifications/admin/notification-templates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"));
    }

    @Test
    void createWithInvalidSyntaxReturnsStructuredErrors() throws Exception {
        TemplateValidationResult result = new TemplateValidationResult(
                List.of(new TemplateValidationError(TemplateValidationError.FIELD_BODY, 5,
                        TemplateValidationError.UNCLOSED_PLACEHOLDER, "Placeholder never closed")),
                List.of(), Set.of());
        when(service.create(any(), any())).thenThrow(new TemplateValidationException(result));

        mvc.perform(asAdmin(post("/api/notifications/admin/notification-templates"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("TPL_A")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/template-validation"))
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_TEMPLATE_INVALID"))
                .andExpect(jsonPath("$.errors[0].code").value("NOTIFICATIONS_TEMPLATE_UNCLOSED_PLACEHOLDER"))
                .andExpect(jsonPath("$.errors[0].field").value("body_template"))
                .andExpect(jsonPath("$.errors[0].params.position").value(5))
                .andExpect(jsonPath("$.errors[0].position").value(5))
                .andExpect(jsonPath("$.errors[0].message").value("Placeholder never closed"));
    }

    @Test
    void updateReturnsTheResultingVersion() throws Exception {
        when(service.update(eq("TPL_A"), any(), any())).thenReturn(response(TemplateStatus.BORRADOR, 2));
        String body = "{\"event_type\":\"" + EVENT + "\",\"title_template\":\"Título\","
                + "\"body_template\":\"Hola {{nombre_usuario}}\",\"required_variables\":[\"nombre_usuario\"]}";

        mvc.perform(asAdmin(put("/api/notifications/admin/notification-templates/TPL_A"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void listReturnsTemplates() throws Exception {
        when(service.list(any(), any(), any())).thenReturn(
                new PageImpl<>(List.of(response(TemplateStatus.APROBADA, 1)), PageRequest.of(0, 20), 1));

        mvc.perform(asAdmin(get("/api/notifications/admin/notification-templates")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value(TemplateStatus.APROBADA.name()))
                .andExpect(jsonPath("$.page.total_elements").value(1));
    }

    @Test
    void getUnknownTemplateReturnsNotFound() throws Exception {
        when(service.get("NOPE")).thenThrow(ApiException.templateNotFound("NOPE"));

        mvc.perform(asAdmin(get("/api/notifications/admin/notification-templates/NOPE")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Template not found"));
    }

    @Test
    void approveWithoutDraftReturnsConflict() throws Exception {
        when(service.approve(eq("TPL_A"), any())).thenThrow(ApiException.noDraftToApprove("TPL_A"));

        mvc.perform(asAdmin(post("/api/notifications/admin/notification-templates/TPL_A/approve")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/template-conflict"));
    }

    @Test
    void deprecateReturnsTheDeprecatedVersion() throws Exception {
        when(service.deprecate(eq("TPL_A"), any())).thenReturn(response(TemplateStatus.DEPRECADA, 1));

        mvc.perform(asAdmin(post("/api/notifications/admin/notification-templates/TPL_A/deprecate")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(TemplateStatus.DEPRECADA.name()));
    }
}
