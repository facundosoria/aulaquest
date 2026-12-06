package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The checks and the audit of the integrity reads: another organization is a plain 404, a stranger is refused. */
class IntegrityReadSupportTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final EvidenceAccessPolicy policy = mock(EvidenceAccessPolicy.class);
    private final EvidenceAccessAuditService audit = mock(EvidenceAccessAuditService.class);
    private final AttemptEnvironmentModePort mode = mock(AttemptEnvironmentModePort.class);
    private final AssessmentProperties properties = mock(AssessmentProperties.class);
    private final ClientIpResolver ip = mock(ClientIpResolver.class);
    private final IntegrityReadSupport support = new IntegrityReadSupport(attempts, policy, audit, mode, properties,
            ip);
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final Authentication authentication = new TestingAuthenticationToken("prof-1", "n", "ROLE_PROFESSOR",
            "ROLE_PERSON");

    private AttemptEntity attempt() {
        return AttemptEntity.builder().id(ATTEMPT).courseCohortId("cohort-1").build();
    }

    @Test
    void anAuthorizedProfessorGetsTheAttemptAndTheReadIsAuditedWithTheirRoles() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt()));
        when(policy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(properties.enabled()).thenReturn(true);
        when(ip.resolve(request)).thenReturn("10.0.0.1");

        assertThat(support.authorize(ATTEMPT, "prof-1", authentication, request, "REPLAY").getId())
                .isEqualTo(ATTEMPT);
        support.granted(ATTEMPT, "prof-1", authentication, request, "REPLAY", 3);

        ArgumentCaptor<EvidenceAccessAuditService.Read> read = ArgumentCaptor.forClass(
                EvidenceAccessAuditService.Read.class);
        verify(audit).granted(read.capture());
        assertThat(read.getValue().action()).isEqualTo("REPLAY");
        assertThat(read.getValue().actorRoles()).isEqualTo("ROLE_PROFESSOR");
        assertThat(read.getValue().itemCount()).isEqualTo(3);
        assertThat(read.getValue().sourceIp()).isEqualTo("10.0.0.1");
    }

    @Test
    void anAttemptOfAnotherOrganizationAnswersTheSameNotFoundAsAMissingOne() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());
        when(policy.missingResource(any())).thenAnswer(call -> new ResourceNotFoundException());

        assertThatThrownBy(() -> support.authorize(ATTEMPT, "prof-1", authentication, request, "SIMILARITY"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(audit, never()).granted(any());
    }

    @Test
    void withoutTheOrganizationGuardAMissingAttemptIsTheEvidenceNotFound() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());
        when(policy.missingResource(any())).thenAnswer(call -> call.getArgument(0));

        assertThatThrownBy(() -> support.authorize(ATTEMPT, "prof-1", authentication, request, "SIMILARITY"))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
    }

    @Test
    void aProfessorWhoDoesNotTeachTheCourseIsRefusedAndTheRefusalIsAudited() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt()));
        when(policy.canReadEvidence(any(), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> support.authorize(ATTEMPT, "prof-2", authentication, request, "PROVENANCE"))
                .isInstanceOf(AssessmentAccessDeniedException.class);

        ArgumentCaptor<EvidenceAccessAuditService.Read> read = ArgumentCaptor.forClass(
                EvidenceAccessAuditService.Read.class);
        verify(audit).denied(read.capture());
        assertThat(read.getValue().action()).isEqualTo("PROVENANCE");
        assertThat(read.getValue().actorId()).isEqualTo("prof-2");
    }

    @Test
    void whenTheEnvironmentIsOffAndTheAttemptIsNotPinnedTheReadIsUnavailable() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt()));
        when(policy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(properties.enabled()).thenReturn(false);
        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.LEGACY);

        assertThatThrownBy(() -> support.authorize(ATTEMPT, "prof-1", authentication, request, "REPLAY"))
                .isInstanceOf(AttemptEnvironmentDisabledException.class);

        when(mode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT);
        assertThat(support.authorize(ATTEMPT, "prof-1", authentication, request, "REPLAY")).isNotNull();
    }
}
