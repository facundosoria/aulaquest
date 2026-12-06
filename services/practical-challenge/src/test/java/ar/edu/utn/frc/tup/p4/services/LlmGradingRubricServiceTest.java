package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class LlmGradingRubricServiceTest {

    private final LlmGradingVersionService versions = mock(LlmGradingVersionService.class);
    private final PracticalChallengeService challenges = mock(PracticalChallengeService.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final AttemptReadAccessPolicy access = mock(AttemptReadAccessPolicy.class);
    private final LlmGradingRubricMapper mapper = new LlmGradingRubricMapper();
    private final LlmGradingRubricService service = new LlmGradingRubricService(versions, challenges, attempts, access, mapper);

    @Test
    void authoringReadAuthorizesBeforeLoadingAnyPrivateRubricContent() {
        when(versions.currentForChallenge("challenge")).thenReturn(Optional.of(snapshot()));

        assertThat(service.authoring("challenge", "teacher")).isPresent();

        var order = inOrder(challenges, versions);
        order.verify(challenges).authorizeRead("challenge", "teacher", false);
        order.verify(versions).currentForChallenge("challenge");
        verifyNoMoreInteractions(challenges);
    }

    @Test
    void deniedChallengeReadNeverLoadsPrivateConfiguration() {
        doThrow(new PracticalChallengeNotFoundException("challenge"))
                .when(challenges).authorizeRead("challenge", "other", false);

        assertThatThrownBy(() -> service.authoring("challenge", "other"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void criteriaReadUsesTheChallengeReadPolicyWithoutLoadingMotorDetail() {
        var version = snapshot();
        when(versions.currentForChallenge("challenge")).thenReturn(Optional.of(version));

        assertThat(service.criteria("challenge", "student", true)).contains(mapper.criteria(version));

        verify(challenges).authorizeRead("challenge", "student", true);
        verifyNoMoreInteractions(challenges);
    }

    @Test
    void nonOwnerAttemptReadFailsBeforeAnyRubricIsLoaded() {
        var attempt = AttemptEntity.builder().id("attempt").studentId("owner").build();
        when(attempts.findByIdWithChallenge("attempt")).thenReturn(Optional.of(attempt));
        doThrow(new AttemptNotFoundException("attempt")).when(access).authorize(attempt, "other", true, false,
                AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);

        assertThatThrownBy(() -> service.attemptCriteria("attempt", "other", true)).isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void unassignedTeacherCannotReadAnAttemptRubric() {
        var attempt = AttemptEntity.builder().id("attempt").courseCohortId("course").build();
        when(attempts.findByIdWithChallenge("attempt")).thenReturn(Optional.of(attempt));
        doThrow(new AssessmentAccessDeniedException()).when(access).authorize(attempt, "other", false, false,
                AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);

        assertThatThrownBy(() -> service.attemptCriteria("attempt", "other", false)).isInstanceOf(AssessmentAccessDeniedException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void unconfiguredAttemptNeverFallsBackToCurrentAuthoringSelection() {
        var attempt = AttemptEntity.builder().id("attempt").studentId("student").build();
        when(attempts.findByIdWithChallenge("attempt")).thenReturn(Optional.of(attempt));
        when(versions.forAttempt("attempt")).thenReturn(Optional.empty());

        assertThat(service.attemptCriteria("attempt", "student", true)).isEmpty();

        var order = inOrder(access, versions);
        order.verify(access).authorize(attempt, "student", true, false, AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);
        order.verify(versions).forAttempt("attempt");
        verifyNoMoreInteractions(versions);
    }

    private static GradingRubricVersion snapshot() {
        return new GradingRubricVersion(UUID.randomUUID(), "challenge", 1,
                DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, DefaultGradingRubric.create());
    }
}
