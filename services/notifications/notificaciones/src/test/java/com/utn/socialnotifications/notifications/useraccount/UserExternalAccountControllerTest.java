package com.utn.socialnotifications.notifications.useraccount;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.notifications.externalgroup.TelegramBindCodeResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class UserExternalAccountControllerTest {

    private final UserExternalAccountService service = mock(UserExternalAccountService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(secured(service))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .build();
    private final UUID userId = UUID.randomUUID();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getViewReturns200WithAccountView() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        UserExternalAccountView view = new UserExternalAccountView(
                userId, true, "*****6789", true,
                List.of("GRADES", "ALERTS"), Set.of("GRADES"), Set.of("ALERTS"), Instant.now(), Instant.now());
        when(service.getView(userId)).thenReturn(view);

        mvc.perform(get("/api/notifications/users/me/external-account"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.telegram_linked").value(true))
                .andExpect(jsonPath("$.discord_linked").value(true))
                .andExpect(jsonPath("$.telegram_chat_id_masked").value("*****6789"));

        verify(service).getView(userId);
    }

    @Test
    void aMalformedSubjectIs401NotA500() throws Exception {
        authenticateSubject("not-a-uuid", "ROLE_STUDENT");

        mvc.perform(get("/api/notifications/users/me/external-account"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        verifyNoInteractions(service);
    }

    @Test
    void issueBindCodeReturns201Created() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        TelegramBindCodeResponse response = new TelegramBindCodeResponse(
                "https://t.me/myBot?start=token123", Instant.parse("2026-10-17T12:00:00Z"));
        when(service.issueBindCode(userId)).thenReturn(response);

        mvc.perform(post("/api/notifications/users/me/external-account/telegram/bind-code"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deepLink").value("https://t.me/myBot?start=token123"));

        verify(service).issueBindCode(userId);
    }

    @Test
    void updatePreferencesReturns200OnValidRequest() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        UserExternalAccountView updated = new UserExternalAccountView(
                userId, false, null, true,
                List.of("GRADES", "ALERTS"), Set.of(), Set.of("GRADES"), Instant.now(), Instant.now());
        when(service.updatePreferences(eq(userId), any())).thenReturn(updated);

        String json = """
                {
                  "discord_categories": ["GRADES"]
                }
                """;

        mvc.perform(put("/api/notifications/users/me/external-account/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discord_linked").value(true));

        verify(service).updatePreferences(eq(userId), any());
    }

    @Test
    void issueDiscordOAuthReturns201Created() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        when(service.issueDiscordOAuth(userId)).thenReturn(
                new DiscordUserOAuthResponse(
                        "https://discord.com/oauth2/authorize?client_id=app&scope=identify",
                        Instant.parse("2026-10-17T12:00:00Z")));

        mvc.perform(post("/api/notifications/users/me/external-account/discord/oauth"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorize_url").value(
                        "https://discord.com/oauth2/authorize?client_id=app&scope=identify"));

        verify(service).issueDiscordOAuth(userId);
    }

    @Test
    void confirmDiscordOAuthReturns200() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        UserExternalAccountView linked = new UserExternalAccountView(
                userId, false, null, true,
                List.of("GRADES", "ALERTS"), Set.of(), Set.of("ALERTS"), Instant.now(), Instant.now());
        when(service.confirmDiscordOAuth(eq(userId), any())).thenReturn(linked);

        String json = """
                {
                  "state": "one-time-state",
                  "code": "oauth-code"
                }
                """;

        mvc.perform(put("/api/notifications/users/me/external-account/discord/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discord_linked").value(true));

        verify(service).confirmDiscordOAuth(eq(userId), any());
    }

    @Test
    void confirmDiscordOAuthRejectsMissingState() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "code": "oauth-code"
                }
                """;

        mvc.perform(put("/api/notifications/users/me/external-account/discord/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='state')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    void confirmDiscordOAuthRejectsBlankCode() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "state": "valid-state",
                  "code": "   "
                }
                """;

        mvc.perform(put("/api/notifications/users/me/external-account/discord/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='code')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    void confirmDiscordOAuthRejectsTooLongState() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "state": "%s",
                  "code": "oauth-code"
                }
                """.formatted("A".repeat(256));

        mvc.perform(put("/api/notifications/users/me/external-account/discord/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='state')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(service);
    }

    @Test
    void confirmDiscordOAuthRejectsTooLongCode() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "state": "valid-state",
                  "code": "%s"
                }
                """.formatted("A".repeat(256));

        mvc.perform(put("/api/notifications/users/me/external-account/discord/callback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field=='code')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(service);
    }

    @Test
    void updatePreferencesRejectsBlankCategory() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "discord_categories": [""]
                }
                """;

        mvc.perform(put("/api/notifications/users/me/external-account/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        verifyNoInteractions(service);
    }

    @Test
    void updatePreferencesRejectsTooLongCategory() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        String json = """
                {
                  "discord_categories": ["%s"]
                }
                """.formatted("A".repeat(51));

        mvc.perform(put("/api/notifications/users/me/external-account/preferences")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.code=='VALIDATION_TOO_LONG')]").exists());

        verifyNoInteractions(service);
    }

    @Test
    void unlinkTelegramReturns204NoContent() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        mvc.perform(delete("/api/notifications/users/me/external-account/telegram"))
                .andExpect(status().isNoContent());

        verify(service).unlinkTelegram(userId);
    }

    @Test
    void unlinkDiscordReturns204NoContent() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        mvc.perform(delete("/api/notifications/users/me/external-account/discord"))
                .andExpect(status().isNoContent());

        verify(service).unlinkDiscord(userId);
    }

    @Test
    void unauthenticatedRequestReturns401() throws Exception {
        mvc.perform(get("/api/notifications/users/me/external-account"))
                .andExpect(status().isUnauthorized());
    }

    private static UserExternalAccountController secured(final UserExternalAccountService accountService) {
        ProxyFactory factory = new ProxyFactory(new UserExternalAccountController(accountService));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        return (UserExternalAccountController) factory.getProxy();
    }

    private void authenticate(final UUID subject, final String role) {
        authenticateSubject(subject.toString(), role);
    }

    private void authenticateSubject(final String subject, final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", subject),
                null,
                List.of(new SimpleGrantedAuthority(role))));
    }

    @RestControllerAdvice
    static final class AccessDeniedAdvice {

        @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
        ResponseEntity<Void> denied() {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            boolean anonymous = authentication == null || !authentication.isAuthenticated()
                    || authentication instanceof AnonymousAuthenticationToken;
            HttpStatus status = anonymous ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            return ResponseEntity.status(status).build();
        }
    }
}
