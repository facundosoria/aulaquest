package com.utn.socialnotifications.notifications.externalgroup;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import com.utn.socialnotifications.support.AuthzTestSecurity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

class CourseExternalGroupControllerTest {

    private final CourseExternalGroupService service = mock(CourseExternalGroupService.class);
    private final CourseGroupAccess access = mock(CourseGroupAccess.class);
    private final OrganizationResourceGuard organizationGuard = mock(OrganizationResourceGuard.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(secured(service, access, organizationGuard))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                    new GlobalExceptionHandler(), new AccessDeniedAdvice())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();
    private final UUID courseId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aStudentCanReadInvitesButCannotEditOrAskForABindCode() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        when(service.view(courseId)).thenReturn(new ExternalGroupView("https://t.me/+curso", null, true, false));

        mvc.perform(get("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.telegramJoinUrl").value("https://t.me/+curso"))
                .andExpect(jsonPath("$.discord_webhook_url").doesNotExist())
                .andExpect(jsonPath("$.telegramReady").value(true));

        mvc.perform(put("/api/notifications/courses/{courseId}/external-groups", courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"discord_invite_url\":\"https://discord.gg/curso\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/telegram/bind-code", courseId))
                .andExpect(status().isForbidden());
        verify(service).view(courseId);
        verify(service, never()).update(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void anonymousCallsAreRejected() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

        mvc.perform(get("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isUnauthorized());
        verify(service, never()).view(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aProfessorReceivesAOneTimeLink() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.issueBindCode(courseId, userId)).thenReturn(
                new TelegramBindCodeResponse("https://t.me/facultad_bot?startgroup=abc", Instant.parse("2026-10-02T12:10:00Z")));

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/telegram/bind-code", courseId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deepLink").value("https://t.me/facultad_bot?startgroup=abc"));
    }

    @Test
    void professor_can_update_with_null_body() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.update(org.mockito.ArgumentMatchers.eq(courseId), org.mockito.ArgumentMatchers.eq(userId),
                org.mockito.ArgumentMatchers.any())).thenReturn(ExternalGroupView.empty());

        mvc.perform(put("/api/notifications/courses/{courseId}/external-groups", courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("null"))
                .andExpect(status().isBadRequest());

        new CourseExternalGroupController(service, access, organizationGuard).update(courseId,
                new GatewayPrincipal("user", userId.toString()), null, null);

        ArgumentCaptor<UpdateExternalGroupRequest> request = ArgumentCaptor.forClass(UpdateExternalGroupRequest.class);
        verify(service).update(org.mockito.ArgumentMatchers.eq(courseId), org.mockito.ArgumentMatchers.eq(userId),
                request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().telegramInviteUrl()).isNull();
        org.assertj.core.api.Assertions.assertThat(request.getValue().discordInviteUrl()).isNull();
        org.assertj.core.api.Assertions.assertThat(request.getValue().discordInviteUrl()).isNull();
    }

    @Test
    void invalid_principal_is_rejected_before_calling_service() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", "not-a-uuid"), null, List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))));

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/telegram/bind-code", courseId))
                .andExpect(status().isUnauthorized());

        verify(service, never()).issueBindCode(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aProfessorCanCloseCampaign() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.closeCampaign(courseId, userId)).thenReturn(
                new ExternalGroupView(null, null, false, false, "CLOSED", null, null, null,
                        Instant.parse("2026-10-02T12:00:00Z"), null, null, false));

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/close", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));

        verify(service).closeCampaign(courseId, userId);
    }

    @Test
    void aProfessorOfAnotherCourseCannotConfigureOrCloseThisOne() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        org.mockito.Mockito.doThrow(ApiException.notTheCourseProfessor())
                .when(access).requireProfessor(org.mockito.ArgumentMatchers.eq(courseId),
                        org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any());

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/close", courseId))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/telegram/bind-code", courseId))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isForbidden());

        verify(service, never()).closeCampaign(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(service, never()).issueBindCode(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(service, never()).purge(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aUserOutsideTheCourseCannotReadItsInvites() throws Exception {
        authenticate(userId, "ROLE_STUDENT");
        org.mockito.Mockito.doThrow(ApiException.notACourseMember())
                .when(access).requireMember(org.mockito.ArgumentMatchers.eq(courseId),
                        org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any());

        mvc.perform(get("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isForbidden());

        verify(service, never()).view(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aProfessorCanReopenAndPurge() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.reopenCampaign(courseId, userId)).thenReturn(ExternalGroupView.empty());
        when(service.purge(courseId, userId)).thenReturn(ExternalGroupView.empty());

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/reopen", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(delete("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isOk());

        verify(access, org.mockito.Mockito.times(2)).requireProfessor(org.mockito.ArgumentMatchers.eq(courseId),
                org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any());
        verify(service).reopenCampaign(courseId, userId);
        verify(service).purge(courseId, userId);
    }

    @Test
    void aStudentCannotReopenOrPurge() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/reopen", courseId))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/notifications/courses/{courseId}/external-groups", courseId))
                .andExpect(status().isForbidden());

        verify(service, never()).reopenCampaign(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(service, never()).purge(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aProfessorReceivesADiscordInviteUrl() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.issueDiscordInvite(courseId, userId)).thenReturn(
                new DiscordBotInviteResponse("https://discord.com/oauth2/authorize?client_id=app",
                        Instant.parse("2026-10-02T12:15:00Z")));

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/discord/invite", courseId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invite_url").value("https://discord.com/oauth2/authorize?client_id=app"));
    }

    @Test
    void aStudentCannotInviteTheDiscordBot() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/discord/invite", courseId))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/notifications/courses/{courseId}/external-groups/discord/callback", courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"state\":\"abc\",\"guild_id\":\"1\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/notifications/courses/{courseId}/external-groups/discord/channels", courseId))
                .andExpect(status().isForbidden());

        verify(service, never()).issueDiscordInvite(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
        verify(service, never()).confirmDiscordInvite(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(service, never()).listDiscordChannels(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aProfessorCanConfirmTheGuildAndListChannels() throws Exception {
        authenticate(userId, "ROLE_PROFESSOR");
        when(service.confirmDiscordInvite(org.mockito.ArgumentMatchers.eq(courseId),
                org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(ExternalGroupView.empty());
        when(service.listDiscordChannels(courseId)).thenReturn(
                new DiscordGuildChannelsResponse(List.of(new DiscordGuildChannelView("2", "avisos", 0))));

        mvc.perform(put("/api/notifications/courses/{courseId}/external-groups/discord/callback", courseId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"state\":\"abc\",\"guild_id\":\"111111111111111111\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/notifications/courses/{courseId}/external-groups/discord/channels", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channels[0].name").value("avisos"));

        verify(service).confirmDiscordInvite(org.mockito.ArgumentMatchers.eq(courseId),
                org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any());
        verify(service).listDiscordChannels(courseId);
    }

    @Test
    void aStudentCannotCloseCampaign() throws Exception {
        authenticate(userId, "ROLE_STUDENT");

        mvc.perform(post("/api/notifications/courses/{courseId}/external-groups/close", courseId))
                .andExpect(status().isForbidden());

        verify(service, never()).closeCampaign(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private static CourseExternalGroupController secured(final CourseExternalGroupService groupService,
                                                         final CourseGroupAccess courseAccess,
                                                         final OrganizationResourceGuard organizationGuard) {
        ProxyFactory factory = new ProxyFactory(
                new CourseExternalGroupController(groupService, courseAccess, organizationGuard));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (CourseExternalGroupController) factory.getProxy();
    }

    private void authenticate(final UUID subject, final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", subject.toString()),
                null,
                List.of(new SimpleGrantedAuthority(role))));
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
