package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTemplateBindingService;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceSolutionSnapshotProvider;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The profile of a re-correction for an attempt that has no pinned rubric: an attempt graded by a global plan
 * falls back to the profile of its plan; any other attempt is still refused.
 */
class RegradeInputsPlanProfileTest {

    private final EvaluationRubricService rubrics = mock(EvaluationRubricService.class);
    private final RegradeInputs inputs = new RegradeInputs(mock(WorkspaceSolutionSnapshotProvider.class),
            mock(InstructorTestFilesProvider.class), rubrics, mock(EngineCorrectionJpaRepository.class),
            mock(AttemptTemplateBindingService.class), mock(BugFixGrading.class));
    private final AttemptEntity attempt = AttemptEntity.builder().id("attempt-1").build();

    @Test
    void anAttemptWithoutAPinnedRubricTakesTheProfileOfItsPlan() {
        EvaluationProfile planProfile = EvaluationProfile.builder().id("plan-retest").version(1).build();
        PlanRegradeProfiles profiles = mock(PlanRegradeProfiles.class);
        when(rubrics.pinnedProfileReadOnly(attempt)).thenReturn(Optional.empty());
        when(profiles.forPlanAttempt(attempt)).thenReturn(Optional.of(planProfile));
        inputs.setPlanProfiles(profiles);

        assertThat(inputs.profile(attempt)).isSameAs(planProfile);
    }

    @Test
    void theCurrentRubricAndItsIdentifierComeFromTheChallengeNotFromTheAttempt() {
        var challenge = mock(ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.class);
        AttemptEntity withChallenge = AttemptEntity.builder().id("attempt-2").practicalChallenge(challenge).build();
        EvaluationProfile current = EvaluationProfile.builder().id("current").version(2).build();
        java.util.UUID id = java.util.UUID.randomUUID();
        when(rubrics.engineProfileOf(challenge)).thenReturn(current);
        when(rubrics.currentProfileId(challenge)).thenReturn(id);
        when(rubrics.engineProfileById(id)).thenReturn(current);

        assertThat(inputs.currentProfile(withChallenge)).isSameAs(current);
        assertThat(inputs.currentProfileId(withChallenge)).isEqualTo(id);
        assertThat(inputs.profileById(id)).isSameAs(current);
    }

    @Test
    void aPinnedRubricAlwaysWinsOverThePlanProfile() {
        EvaluationProfile pinned = EvaluationProfile.builder().id("pinned").version(1).build();
        PlanRegradeProfiles profiles = mock(PlanRegradeProfiles.class);
        when(rubrics.pinnedProfileReadOnly(attempt)).thenReturn(Optional.of(pinned));
        inputs.setPlanProfiles(profiles);

        assertThat(inputs.profile(attempt)).isSameAs(pinned);
    }

    @Test
    void withoutAPinAndWithoutAPlanTheAttemptCannotBeRegraded() {
        when(rubrics.pinnedProfileReadOnly(attempt)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> inputs.profile(attempt)).isInstanceOf(RegradeConflictException.class);

        PlanRegradeProfiles profiles = mock(PlanRegradeProfiles.class);
        when(profiles.forPlanAttempt(attempt)).thenReturn(Optional.empty());
        inputs.setPlanProfiles(profiles);
        assertThatThrownBy(() -> inputs.profile(attempt)).isInstanceOf(RegradeConflictException.class);
    }
}
