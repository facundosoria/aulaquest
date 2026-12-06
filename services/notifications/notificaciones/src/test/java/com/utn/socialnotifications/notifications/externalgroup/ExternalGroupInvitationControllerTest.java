package com.utn.socialnotifications.notifications.externalgroup;

import ar.edu.utn.frc.tup.p4.authz.AuthzExceptionHandler;
import com.utn.socialnotifications.common.web.NotificationsAuthzErrorResponder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.support.AuthzTestSecurity;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ExternalGroupInvitationControllerTest {

    private static final String BASE = "/api/notifications/external-invitations";

    private final ExternalGroupInvitationService service = mock(ExternalGroupInvitationService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(secured(service))
            .addPlaceholderValue("app.api.private-path", "/api/notifications")
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .setControllerAdvice(new AuthzExceptionHandler(new NotificationsAuthzErrorResponder()),
                    new GlobalExceptionHandler(), new CourseExternalGroupControllerTest.AccessDeniedAdvice())
            .addFilters(AuthzTestSecurity.authenticationHeaders())
            .build();
    private final UUID courseId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void aStudentListsTheirPendingInvitationsInSnakeCase() throws Exception {
        authenticate("ROLE_STUDENT");
        when(service.pending(userId)).thenReturn(List.of(new ExternalInvitationResponse(courseId, "Programación II",
                ExternalGroupChannel.TELEGRAM, "https://t.me/+curso", Instant.parse("2026-10-24T12:00:00Z"))));

        mvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].course_id").value(courseId.toString()))
                .andExpect(jsonPath("$[0].course_name").value("Programación II"))
                .andExpect(jsonPath("$[0].channel").value("TELEGRAM"))
                .andExpect(jsonPath("$[0].invite_url").value("https://t.me/+curso"));
    }

    @Test
    void acceptingReturnsTheLinkAndDecliningAnswersNoContent() throws Exception {
        authenticate("ROLE_STUDENT");
        when(service.accept(userId, courseId, ExternalGroupChannel.DISCORD))
                .thenReturn(new ExternalInvitationAcceptedResponse("https://discord.gg/curso"));

        mvc.perform(post(BASE + "/{courseId}/discord/accept", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.invite_url").value("https://discord.gg/curso"));
        mvc.perform(post(BASE + "/{courseId}/TELEGRAM/decline", courseId))
                .andExpect(status().isNoContent());

        verify(service).decline(userId, courseId, ExternalGroupChannel.TELEGRAM);
    }

    @Test
    void anUnknownGroupIsNotFound() throws Exception {
        authenticate("ROLE_STUDENT");

        mvc.perform(post(BASE + "/{courseId}/whatsapp/accept", courseId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_EXTERNAL_INVITATION_NOT_FOUND"));
    }

    @Test
    void onlyProfessorsListTheCoursesTheyManage() throws Exception {
        authenticate("ROLE_STUDENT");
        mvc.perform(get(BASE + "/courses")).andExpect(status().isForbidden());
        verify(service, never()).managedCourses(userId);

        authenticate("ROLE_PROFESSOR");
        when(service.managedCourses(userId)).thenReturn(List.of(
                new ManagedCourseResponse(courseId, "Programación II", ExternalGroupView.empty())));
        mvc.perform(get(BASE + "/courses"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].course_name").value("Programación II"))
                .andExpect(jsonPath("$[0].groups.status").value("ACTIVE"));
    }

    private static ExternalGroupInvitationController secured(final ExternalGroupInvitationService invitations) {
        ProxyFactory factory = new ProxyFactory(new ExternalGroupInvitationController(invitations));
        factory.addAdvisor(AuthorizationManagerBeforeMethodInterceptor.preAuthorize());
        factory.addAdvisor(AuthzTestSecurity.legacyRolePermissionAdvisor());
        return (ExternalGroupInvitationController) factory.getProxy();
    }

    private void authenticate(final String role) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new GatewayPrincipal("user", userId.toString()), null, List.of(new SimpleGrantedAuthority(role))));
    }
}
