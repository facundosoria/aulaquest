package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.CodeReviewController;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionRequeueResponse;
import ar.edu.utn.frc.tup.p4.controllers.AttemptCorrectionController;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import ar.edu.utn.frc.tup.p4.services.CorrectionRequeueService;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.web.ChallengeProvisioningController;
import ar.edu.utn.frc.tup.p4.workspace.web.TemplateAuthoringController;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeProvisioningStatusResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.mock.web.MockServletContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The person barrier must not remove deliberate service reads or the published owner view. */
class MixedControllerServiceAccessTest {
    private static final String SERVICE = "motor-service";
    private static final String ATTEMPT = "attempt";
    private static final UUID CORRECTION = UUID.fromString("50000000-0000-4000-8000-000000000001");
    private final WorkspaceService workspace = mock(WorkspaceService.class);
    private final ChallengeProvisioningService provisioning = mock(ChallengeProvisioningService.class);
    private final CorrectionQueryService corrections = mock(CorrectionQueryService.class);
    private final CorrectionRequeueService requeues = mock(CorrectionRequeueService.class);
    private final AttemptCodeReviewService reviews = mock(AttemptCodeReviewService.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final EvidenceAccessPolicy evidence = mock(EvidenceAccessPolicy.class);
    private final LlmGradingFeedbackService feedback = mock(LlmGradingFeedbackService.class);
    private final PermissionSource permissions = mock(PermissionSource.class);

    @AfterEach
    void clearsIdentity() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void serviceReadsRemainAvailableButPersonMutationsRemainDenied(AuthzProperties.Mode mode) throws Exception {
        when(workspace.contentStatus("challenge", SERVICE, true)).thenReturn(new ChallengeContentStatus(true, List.of()));
        var status = mock(ChallengeProvisioningStatusResponse.class);
        when(provisioning.status("challenge", SERVICE, true)).thenReturn(status);
        var correction = CorrectionResponse.builder().attemptId(ATTEMPT).build();
        when(corrections.findLatest(ATTEMPT, SERVICE, false, true)).thenReturn(correction);
        when(corrections.findById(ATTEMPT, CORRECTION, SERVICE, false, true)).thenReturn(correction);
        var summary = mock(CorrectionSummaryResponse.class);
        when(corrections.summary(ATTEMPT, SERVICE, false, true, "en")).thenReturn(summary);
        try (var context = context(mode)) {
            Authentication caller = authenticate("service", SERVICE,
                    "MS,practical-challenge.ping.read,practical-challenge.challenge-authoring.read");
            var templates = context.getBean(TemplateAuthoringController.class);
            assertThat(templates.contentStatus("challenge", caller).complete()).isTrue();
            templates.contentExists("challenge");
            var challenges = context.getBean(ChallengeProvisioningController.class);
            assertThat(challenges.status("challenge", caller)).isSameAs(status);
            var controller = context.getBean(AttemptCorrectionController.class);
            assertThat(controller.findLatest(ATTEMPT, caller, "en", new MockHttpServletResponse())).isSameAs(correction);
            assertThat(controller.findById(ATTEMPT, CORRECTION, caller, "en", new MockHttpServletResponse()))
                    .isSameAs(correction);
            assertThat(controller.summary(ATTEMPT, caller, "en", new MockHttpServletResponse())).isSameAs(summary);
            assertThatThrownBy(() -> challenges.retry("challenge", caller)).isInstanceOf(PermissionDeniedException.class);
            assertThatThrownBy(() -> controller.requeue(ATTEMPT, CORRECTION, caller))
                    .isInstanceOf(PermissionDeniedException.class);
            verify(provisioning, never()).retry("challenge", SERVICE);
            verifyNoInteractions(requeues, permissions);
            verify(workspace).contentStatus("challenge", SERVICE, true);
            verify(workspace).contentExists("challenge");
            verify(corrections).findLatest(ATTEMPT, SERVICE, false, true);
            verify(corrections).findById(ATTEMPT, CORRECTION, SERVICE, false, true);
            verify(corrections).summary(ATTEMPT, SERVICE, false, true, "en");
        }
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void aGrantedProfessorCanStillRequeue(AuthzProperties.Mode mode) throws Exception {
        UUID professor = UUID.fromString("50000000-0000-4000-8000-000000000004");
        UUID organization = UUID.fromString("50000000-0000-4000-8000-000000000003");
        when(permissions.load(professor)).thenReturn(new PermissionSnapshot(professor, organization, 1,
                Set.of("practical-challenge.correction.requeue")));
        var result = mock(CorrectionRequeueResponse.class);
        when(requeues.requeue(ATTEMPT, CORRECTION, professor.toString())).thenReturn(result);
        try (var context = context(mode)) {
            Authentication caller = authenticate("user", professor.toString(), "PROFESSOR");
            assertThat(context.getBean(AttemptCorrectionController.class).requeue(ATTEMPT, CORRECTION, caller))
                    .isSameAs(result);
            verify(requeues).requeue(ATTEMPT, CORRECTION, professor.toString());
        }
    }

    @ParameterizedTest
    @EnumSource(AuthzProperties.Mode.class)
    void thePublishedOwnerViewNeedsNoTeacherPermission(AuthzProperties.Mode mode) throws Exception {
        String owner = "50000000-0000-4000-8000-000000000002";
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId(owner).build()));
        when(reviews.publishedView(ATTEMPT)).thenReturn(new AttemptCodeReviewService.CodeReviewView(List.of(), null));
        when(feedback.publishedForAttempt(ATTEMPT)).thenReturn(Optional.empty());
        try (var context = context(mode)) {
            Authentication caller = authenticate("user", owner, "STUDENT");
            var result = context.getBean(CodeReviewController.class).published(ATTEMPT, owner, caller);
            assertThat(result.getStatusCode().value()).isEqualTo(200);
            assertThat(result.getBody().published()).isEmpty();
            verify(reviews).publishedView(ATTEMPT);
            verifyNoInteractions(evidence, permissions);
        }
    }

    private GenericWebApplicationContext context(AuthzProperties.Mode mode) {
        var context = new GenericWebApplicationContext(new MockServletContext());
        context.registerBean(PermissionSource.class, () -> permissions);
        new AnnotatedBeanDefinitionReader(context).register(SecurityConfiguration.class);
        context.registerBean(TemplateAuthoringController.class, () -> new TemplateAuthoringController(workspace, provisioning));
        context.registerBean(ChallengeProvisioningController.class, () -> new ChallengeProvisioningController(provisioning));
        context.registerBean(AttemptCorrectionController.class, () -> new AttemptCorrectionController(corrections, requeues,
                mock(ar.edu.utn.frc.tup.p4.services.GradingPlanAiPendingService.class)));
        context.registerBean(CodeReviewController.class, () -> new CodeReviewController(reviews, attempts, evidence,
                mock(ClosedCourseGuard.class), feedback));
        context.refresh();
        context.getBean(AuthzProperties.class).setMode(mode);
        return context;
    }

    private static Authentication authenticate(String type, String id, String roles) throws Exception {
        var request = new MockHttpServletRequest();
        request.setRequestURI("/api/practical-challenge/challenges/challenge/content/status");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, type);
        request.addHeader(IdentityHeaders.SERVICE_ID, id);
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, roles);
        request.addHeader(IdentityHeaders.USER_ID, id);
        request.addHeader(IdentityHeaders.USER_ROLES, roles);
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, "50000000-0000-4000-8000-000000000003");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        new GatewayIdentityFilter("/api/practical-challenge").doFilter(request,
                new MockHttpServletResponse(), (incoming, outgoing) -> { });
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    @Import({AuthzAutoConfiguration.class, AuthzConfiguration.class})
    static class SecurityConfiguration {
    }
}
