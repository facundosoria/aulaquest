package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A save answers before its certification finishes (or after it failed off the request thread). An attempt that
 * starts in that window certifies the version on demand instead of being refused as "not certified".
 */
class AttemptTemplateBindingOnDemandCertificationTest {

    private static final String SHA = "a".repeat(40);

    private final WorkspaceService workspaceService = mock(WorkspaceService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);

    private AttemptTemplateBindingService service;

    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() {
        service = new AttemptTemplateBindingService(mock(BugFixBaselineService.class),
                mock(PracticalChallengeJpaRepository.class), mock(ReferenceSolutionJpaRepository.class),
                mock(AttemptJpaRepository.class), mock(AttemptTemplateBindingJpaRepository.class),
                mock(EvaluationRubricService.class));
        service.setTemplateCertifier(provider);
        when(provider.getIfAvailable()).thenReturn(workspaceService);
        challenge = PracticalChallengeEntity.builder().id("challenge-1").build();
        challenge.recordVersionCommitSha(SHA);
    }

    @Test
    void anUncertifiedVersionIsCertifiedNowAndTheAttemptProceeds() {
        when(workspaceService.certifyCurrentVersionOnDemand("challenge-1")).thenReturn(true);

        service.ensureCertified(challenge);

        assertThat(challenge.getSanitizedTemplateCommitSha()).isEqualTo(SHA);
        AttemptTemplateBindingService.requireCertifiedSanitizedTemplate(challenge);
    }

    @Test
    void whenTheReadbackFailsTheVersionStaysUncertifiedAndTheAttemptIsRefusedAsBefore() {
        when(workspaceService.certifyCurrentVersionOnDemand("challenge-1")).thenReturn(false);

        service.ensureCertified(challenge);

        assertThatThrownBy(() -> AttemptTemplateBindingService.requireCertifiedSanitizedTemplate(challenge))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
    }

    @Test
    void aVersionAlreadyCertifiedIsNotReadBackAgain() {
        challenge.certifySanitizedTemplateCommitSha(SHA);

        service.ensureCertified(challenge);

        verify(workspaceService, never()).certifyCurrentVersionOnDemand("challenge-1");
    }
}
