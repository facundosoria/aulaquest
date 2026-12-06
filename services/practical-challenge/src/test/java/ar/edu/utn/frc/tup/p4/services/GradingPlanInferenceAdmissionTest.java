package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.CourseAiPermissionProvider;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The permission handed to the reservation: provider first and fail closed, frozen switch otherwise. */
@SuppressWarnings({"unchecked", "PMD.CommentSize", "PMD.AtLeastOneConstructor"})
class GradingPlanInferenceAdmissionTest {

    private static final Instant NOW = Instant.parse("2026-05-01T10:00:00Z");
    private static final String ATTEMPT = "attempt-1";
    private static final String COURSE = "course-1";

    private final GradingPlanRunJpaRepository runs = mock(GradingPlanRunJpaRepository.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ObjectProvider<CourseAiPermissionProvider> provider = mock(ObjectProvider.class);
    private final GradingPlanRunService coordinator = mock(GradingPlanRunService.class);
    private final GradingPlanRunService.Claim claim = new GradingPlanRunService.Claim(UUID.randomUUID(),
            UUID.randomUUID(), "item", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "sha", null);
    private final GradingInferenceRequest request = mock(GradingInferenceRequest.class);
    private final GradingPlanInferenceAdmission admission =
            new GradingPlanInferenceAdmission(runs, attempts, provider, coordinator);

    @Test
    void withoutAProviderAnEnabledSwitchIsTheInterimEnabledPermission() {
        attempt(true);
        when(provider.getIfAvailable()).thenReturn(null);

        reserve();

        verify(coordinator).reserveLlm(claim, request, true, AiPermission.ENABLED, NOW);
    }

    @Test
    void withoutAProviderADisabledSwitchStillReportsEnabledSoTheSwitchItselfBlocks() {
        attempt(false);
        when(provider.getIfAvailable()).thenReturn(null);

        reserve();

        verify(coordinator).reserveLlm(claim, request, false, AiPermission.ENABLED, NOW);
    }

    @Test
    void aPresentProviderKeepsPriorityOverAnEnabledSwitch() {
        attempt(true);
        for (AiPermission answer : new AiPermission[] {AiPermission.ENABLED, AiPermission.DISABLED,
            AiPermission.UNAVAILABLE}) {
            when(provider.getIfAvailable()).thenReturn(course -> answer);

            reserve();

            verify(coordinator).reserveLlm(claim, request, true, answer, NOW);
        }
    }

    @Test
    void aPresentProviderIsNotOverriddenByADisabledSwitch() {
        attempt(false);
        when(provider.getIfAvailable()).thenReturn(course -> AiPermission.ENABLED);

        reserve();

        verify(coordinator).reserveLlm(claim, request, false, AiPermission.ENABLED, NOW);
    }

    @Test
    void aPresentProviderThatAnswersNullFailsClosedEvenWithAnEnabledSwitch() {
        attempt(true);
        when(provider.getIfAvailable()).thenReturn(course -> null);

        reserve();

        verify(coordinator).reserveLlm(claim, request, true, AiPermission.UNAVAILABLE, NOW);
    }

    @Test
    void theProviderIsAskedForTheCourseOfTheAttempt() {
        attempt(true);
        var asked = new String[1];
        when(provider.getIfAvailable()).thenReturn(course -> {
            asked[0] = course;
            return AiPermission.ENABLED;
        });

        reserve();

        assertThat(asked[0]).isEqualTo(COURSE);
    }

    private void reserve() {
        admission.reserve(claim, request, NOW);
    }

    private void attempt(boolean llmAllowed) {
        var attempt = mock(AttemptEntity.class);
        when(attempt.isLlmAllowed()).thenReturn(llmAllowed);
        when(attempt.getCourseCohortId()).thenReturn(COURSE);
        when(runs.findAttemptIdentity(claim.runId())).thenReturn(Optional.of(ATTEMPT));
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(coordinator.reserveLlm(any(), any(), eq(llmAllowed), any(), any())).thenReturn(Optional.empty());
    }
}
