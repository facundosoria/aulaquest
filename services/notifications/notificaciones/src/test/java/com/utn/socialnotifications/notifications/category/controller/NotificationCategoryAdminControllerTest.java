package com.utn.socialnotifications.notifications.category.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.GlobalOrganizationScopeGuard;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.CategoryEdit;
import com.utn.socialnotifications.notifications.category.service.NotificationCategoryService.NewCategory;
import com.utn.socialnotifications.notifications.category.service.NotificationTypeMappingService;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.support.WireMockMvc;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Exercises {@link NotificationCategoryAdminController} with the starter's real permission advisor,
 * so a caller without the legacy admin role is rejected before the mocked services are invoked.
 */
class NotificationCategoryAdminControllerTest {

    private static final String BASE = "/api/notifications/admin/notification-categories";

    private static final String ADMIN_ID = "8f9c2a1e-0000-4000-8000-000000000001";

    private static final Instant UPDATED_AT = Instant.parse("2026-10-15T12:00:00Z");

    private final NotificationCategoryService categories = mock(NotificationCategoryService.class);

    private final NotificationTypeMappingService mappings = mock(NotificationTypeMappingService.class);

    private final MockMvc mvc = WireMockMvc.standalone(securedController(categories, mappings))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                    new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();

    private static NotificationCategoryAdminController securedController(
            final NotificationCategoryService categoryService, final NotificationTypeMappingService mappingService) {
        ProxyFactory factory = new ProxyFactory(new NotificationCategoryAdminController(categoryService,
                mappingService, new GlobalOrganizationScopeGuard(List.of(UUID.fromString(ADMIN_ID)))));
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (NotificationCategoryAdminController) factory.getProxy();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ---- Authorization ----

    @Test
    void anAdminListsEveryCategory() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(categories.list()).thenReturn(List.of(view("CHAT", "Chat", 10, true, List.of("CHAT_MESSAGE")),
                view("OTHER", "Otros", 999, true, List.of())));

        mvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].code").value("CHAT"))
                .andExpect(jsonPath("$[0].default_label").value("Chat"))
                .andExpect(jsonPath("$[0].sort_order").value(10))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].types[0]").value("CHAT_MESSAGE"))
                .andExpect(jsonPath("$[0].updated_by").value(ADMIN_ID));
    }

    @Test
    void aProfessorIsForbidden() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_PROFESSOR");

        mvc.perform(get(BASE)).andExpect(status().isForbidden());

        verifyNoInteractions(categories, mappings);
    }

    @Test
    void aStudentCannotChangeTheCatalog() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_STUDENT");

        mvc.perform(delete(BASE + "/CHAT").param("reason", "cleanup")).andExpect(status().isForbidden());
        mvc.perform(put(BASE + "/types/CHAT_MESSAGE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category_code\":\"CHAT\",\"reason\":\"r\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(categories, mappings);
    }

    @Test
    void anOrganizationAdminCannotReadOrChangeTheGlobalCatalog() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        String organization = "11111111-1111-4111-8111-111111111111";

        mvc.perform(get(BASE).header("X-Organization-Id", organization)).andExpect(status().isForbidden());
        mvc.perform(post(BASE).header("X-Organization-Id", organization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"X\",\"default_label\":\"X\",\"sort_order\":1,\"reason\":\"r\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/CHAT").header("X-Organization-Id", organization).param("reason", "cleanup"))
                .andExpect(status().isForbidden());
        mvc.perform(put(BASE + "/types/CHAT_MESSAGE").header("X-Organization-Id", organization)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category_code\":\"CHAT\",\"reason\":\"r\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(categories, mappings);
    }

    @Test
    void anAnonymousCallerIsUnauthorized() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key",
                "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

        mvc.perform(get(BASE + "/types")).andExpect(status().isUnauthorized());

        verifyNoInteractions(categories, mappings);
    }

    @Test
    void anAdminWithoutSubjectIsRejected() throws Exception {
        authenticateAs(" ", "ROLE_ADMIN");

        mvc.perform(delete(BASE + "/CHAT").param("reason", "cleanup")).andExpect(status().isForbidden());

        verifyNoInteractions(categories);
    }

    // ---- Categories ----

    @Test
    void createReturns201WithALocationBuiltFromTheRequestPath() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(categories.create(new NewCategory("MARKET", "Mercado", 40), ADMIN_ID, "new filter"))
                .thenReturn(view("MARKET", "Mercado", 40, true, List.of()));

        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"MARKET\",\"default_label\":\"Mercado\",\"sort_order\":40,"
                                + "\"reason\":\"new filter\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", BASE + "/MARKET"))
                .andExpect(jsonPath("$.code").value("MARKET"))
                .andExpect(jsonPath("$.system_defined").value(false));
    }

    @Test
    void createRejectsAnInvalidBodyBeforeTheService() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"bad code\",\"default_label\":\"\",\"sort_order\":1}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(categories);
    }

    @Test
    void createOfAnExistingCodeIsAConflict() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(categories.create(any(), anyString(), anyString())).thenThrow(ApiException.categoryAlreadyExists(null));

        mvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CHAT\",\"default_label\":\"Chat\",\"sort_order\":1,"
                                + "\"reason\":\"dup\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void updateForwardsOnlyTheChangedFields() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(categories.update("CHAT", new CategoryEdit(null, null, false), ADMIN_ID, "hide"))
                .thenReturn(view("CHAT", "Chat", 10, false, List.of()));

        mvc.perform(patch(BASE + "/CHAT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false,\"reason\":\"hide\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void updateWithoutAnyChangeIsRejected() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(patch(BASE + "/CHAT").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"nothing\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(categories);
    }

    @Test
    void updateOfAnUnknownCategoryIsNotFound() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(categories.update(eq("NOPE"), any(), anyString(), anyString())).thenThrow(ApiException.categoryNotFound());

        mvc.perform(patch(BASE + "/NOPE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"default_label\":\"x\",\"reason\":\"r\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteReturns204() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(delete(BASE + "/CHAT").param("reason", "merged into SOCIAL"))
                .andExpect(status().isNoContent());

        verify(categories).delete("CHAT", ADMIN_ID, "merged into SOCIAL");
    }

    @Test
    void deleteWithoutReasonIsRejectedAtTheHttpLayer() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(delete(BASE + "/CHAT")).andExpect(status().isBadRequest());

        verifyNoInteractions(categories);
    }

    @Test
    void deletingOtherIsAConflict() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        doThrow(ApiException.systemCategoryProtected()).when(categories).delete("OTHER", ADMIN_ID, "try");

        mvc.perform(delete(BASE + "/OTHER").param("reason", "try")).andExpect(status().isConflict());
    }

    // ---- Type mappings ----

    @Test
    void listsMappingsAndUnmappedTypes() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(mappings.list()).thenReturn(List.of(new NotificationTypeCategory("CHAT_MESSAGE", "CHAT", ADMIN_ID,
                UPDATED_AT)));
        when(mappings.unmappedTypes()).thenReturn(List.of("LEGACY_TYPE"));

        mvc.perform(get(BASE + "/types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].notification_type").value("CHAT_MESSAGE"))
                .andExpect(jsonPath("$[0].category_code").value("CHAT"));
        mvc.perform(get(BASE + "/types/unmapped"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("LEGACY_TYPE"));
    }

    @Test
    void assignReturnsTheStoredMapping() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(mappings.assign("LEGACY_TYPE", "CHAT", ADMIN_ID, "belongs to chat"))
                .thenReturn(new NotificationTypeCategory("LEGACY_TYPE", "CHAT", ADMIN_ID, UPDATED_AT));

        mvc.perform(put(BASE + "/types/LEGACY_TYPE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category_code\":\"CHAT\",\"reason\":\"belongs to chat\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notification_type").value("LEGACY_TYPE"))
                .andExpect(jsonPath("$.category_code").value("CHAT"))
                .andExpect(jsonPath("$.updated_by").value(ADMIN_ID));
    }

    @Test
    void assignRejectsAMalformedCategoryCode() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(put(BASE + "/types/LEGACY_TYPE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category_code\":\"chat\",\"reason\":\"r\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(mappings);
    }

    @Test
    void assignToAnUnknownCategoryIsNotFound() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");
        when(mappings.assign(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(ApiException.categoryNotFound());

        mvc.perform(put(BASE + "/types/LEGACY_TYPE").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category_code\":\"NOPE\",\"reason\":\"r\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unassignReturns204() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(delete(BASE + "/types/LEGACY_TYPE").param("reason", "back to other"))
                .andExpect(status().isNoContent());

        verify(mappings).unassign("LEGACY_TYPE", ADMIN_ID, "back to other");
    }

    @Test
    void unassignWithoutReasonIsRejectedAtTheHttpLayer() throws Exception {
        authenticateAs(ADMIN_ID, "ROLE_ADMIN");

        mvc.perform(delete(BASE + "/types/LEGACY_TYPE")).andExpect(status().isBadRequest());

        verifyNoInteractions(mappings);
    }

    private static void authenticateAs(final String subjectId, final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", subjectId), null, List.of(new SimpleGrantedAuthority(role))));
    }

    private static CategoryView view(final String code, final String label, final int order, final boolean active,
                                     final List<String> types) {
        return new CategoryView(code, label, order, active, "OTHER".equals(code), ADMIN_ID, UPDATED_AT, types);
    }

    /** Maps method-security denials the way the security filter chain does: 401 anonymous, 403 otherwise. */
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
