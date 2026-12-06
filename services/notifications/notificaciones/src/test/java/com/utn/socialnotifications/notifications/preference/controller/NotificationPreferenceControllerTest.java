package com.utn.socialnotifications.notifications.preference.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.preference.dto.NotificationPreferencesResponse;
import com.utn.socialnotifications.notifications.preference.dto.UpdateNotificationPreferencesRequest;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

@DisplayName("HU-19 — NotificationPreferenceController Security & Web Contract Tests")
class NotificationPreferenceControllerTest {

    private final NotificationPreferenceService service = mock(NotificationPreferenceService.class);
    private final MockMvc mvc = WireMockMvc.standalone(securedController(service))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .build();
    private final UUID userId = UUID.randomUUID();

    private static NotificationPreferenceController securedController(final NotificationPreferenceService service) {
        ProxyFactory factory = new ProxyFactory(new NotificationPreferenceController(service));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (NotificationPreferenceController) factory.getProxy();
    }

    private void authenticateAsUser() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new GatewayPrincipal("user", userId.toString()), null, List.of()));
    }

    private void authenticateAsService() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        new GatewayPrincipal("service", "ms-other"), null, List.of()));
    }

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
    @DisplayName("CA1 & CA2: GET /api/notifications/preferences devuelve 200 con categorías y sonido")
    void getPreferencesReturns200ForUser() throws Exception {
        authenticateAsUser();
        when(service.getPreferences(userId)).thenReturn(new NotificationPreferencesResponse(
                Map.of("MENSAJES", true, "SUBASTAS", true), true));

        mvc.perform(get("/api/notifications/preferences"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sound_enabled").value(true))
                .andExpect(jsonPath("$.categories.MENSAJES").value(true));
    }

    @Test
    @DisplayName("CA5: PUT /api/notifications/preferences actualiza preferencias y devuelve 200")
    void updatePreferencesReturns200ForUser() throws Exception {
        authenticateAsUser();
        when(service.updatePreferences(eq(userId), any())).thenReturn(new NotificationPreferencesResponse(
                Map.of("SUBASTAS", false), false));

        mvc.perform(put("/api/notifications/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":{\"SUBASTAS\":false},\"sound_enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sound_enabled").value(false))
                .andExpect(jsonPath("$.categories.SUBASTAS").value(false));

        verify(service).updatePreferences(eq(userId), any(UpdateNotificationPreferencesRequest.class));
    }

    @Test
    @DisplayName("CA6: PUT con categoría inválida responde 400 Bad Request")
    void updatePreferencesWithInvalidCategoryReturns400() throws Exception {
        authenticateAsUser();
        when(service.updatePreferences(eq(userId), any())).thenThrow(ApiException.badRequest("Unknown category"));

        mvc.perform(put("/api/notifications/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categories\":{\"INVALIDA\":false}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA7: Solicitud sin autenticación responde 401 Unauthorized")
    void unauthenticatedRequestReturns401() throws Exception {
        authenticateAsAnonymous();

        mvc.perform(get("/api/notifications/preferences"))
                .andExpect(status().isUnauthorized());

        mvc.perform(put("/api/notifications/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sound_enabled\":false}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("CA7: Solicitud de servicio responde 403 Forbidden")
    void servicePrincipalRequestReturns403() throws Exception {
        authenticateAsService();

        mvc.perform(get("/api/notifications/preferences"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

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
