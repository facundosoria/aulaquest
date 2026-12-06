package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanSimulationViews;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Who may read and who may change the grading plan, its plan prompts and its previews of a challenge
 * with a course cohort: a teacher of the cohort reads them, a professor or coordinator edits them, a
 * read-only teacher gets 403 on any change, and anyone else gets 404. A challenge without a cohort keeps
 * the creator rule.
 */
class GradingPlanCohortAccessTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String COHORT = "cohort-1";
    private static final String CREATOR = "teacher";
    private static final String CO_TEACHER = "co-teacher";
    private static final String READ_ONLY_TEACHER = "reader";
    private static final String STRANGER = "stranger";
    private static final UUID PLAN = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID RUBRIC = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final String ITEM = "item-1";
    private static final String REACHED_NORMALIZATION = "reached the normalization";

    private PracticalChallengeJpaRepository challenges;
    private TeachingMembershipPort memberships;
    private ChallengeAccessPolicy access;
    private GradingPlanVersionJpaRepository versions;
    private GradingPlanSelectionJpaRepository selections;
    private GradingPlanLlmProjectionJpaRepository projections;
    private LlmGradingPromptReviewService review;
    private GradingPlanNormalizer normalizer;
    private GradingPlanPromptApprovals approvals;
    private GradingPlanAuthoringService authoring;
    private GradingPlanPromptService prompts;
    private GradingPlanPromptDraftService drafts;
    private GradingPlanSimulationService simulation;

    @BeforeEach
    void setUp() {
        challenges = mock(PracticalChallengeJpaRepository.class);
        memberships = mock(TeachingMembershipPort.class);
        access = new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships));
        versions = mock(GradingPlanVersionJpaRepository.class);
        selections = mock(GradingPlanSelectionJpaRepository.class);
        projections = mock(GradingPlanLlmProjectionJpaRepository.class);
        review = mock(LlmGradingPromptReviewService.class);
        normalizer = mock(GradingPlanNormalizer.class);
        approvals = mock(GradingPlanPromptApprovals.class);
        var em = mock(EntityManager.class);
        authoring = new GradingPlanAuthoringService(challenges, versions, selections, em, normalizer,
                mock(GradingPlanProjectionService.class), approvals, access);
        prompts = new GradingPlanPromptService(versions, projections, review, challenges, em, selections, approvals,
                authoring, access);
        drafts = new GradingPlanPromptDraftService(challenges, access);
        simulation = new GradingPlanSimulationService(challenges, normalizer, access);

        teach(CO_TEACHER, TeachingRole.PROFESSOR);
        teach(READ_ONLY_TEACHER, TeachingRole.PROFESSOR_READ_ONLY);
        givenChallenge(challenge(COHORT));
        when(selections.findById(CHALLENGE)).thenReturn(Optional.empty());
        when(normalizer.normalize(any(), anyBoolean()))
                .thenThrow(new IllegalStateException(REACHED_NORMALIZATION));
    }

    @Test
    void aTeacherOfTheCohortReadsThePlanAndTheReadOnlyTeacherReadsItToo() {
        assertThat(authoring.read(CHALLENGE, CO_TEACHER).candidate()).isNull();
        assertThat(authoring.read(CHALLENGE, READ_ONLY_TEACHER).candidate()).isNull();
    }

    @Test
    void aProfessorOfTheCohortMayEditThePlanAndTheReadOnlyTeacherIsForbiddenToSave() {
        assertThatThrownBy(() -> authoring.save(CHALLENGE, CO_TEACHER, writeRequest()))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> authoring.save(CHALLENGE, READ_ONLY_TEACHER, writeRequest()))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(selections, never()).save(any());
    }

    @Test
    void aNonTeacherGetsNotFoundAndTheCreatorLosesItsAccessToTheCohortPlan() {
        for (String caller : List.of(STRANGER, CREATOR)) {
            assertThatThrownBy(() -> authoring.read(CHALLENGE, caller))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> authoring.save(CHALLENGE, caller, writeRequest()))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
        }
    }

    @Test
    void withoutACohortOnlyTheCreatorReadsAndEditsThePlan() {
        givenChallenge(challenge(null));

        assertThat(authoring.read(CHALLENGE, CREATOR).candidate()).isNull();
        assertThatThrownBy(() -> authoring.save(CHALLENGE, CREATOR, writeRequest()))
                .isInstanceOf(GradingPlanConflictException.class);
        assertThatThrownBy(() -> authoring.read(CHALLENGE, CO_TEACHER))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void withoutACohortOnlyTheCreatorReadsThePromptsDraftsAndSimulations() {
        givenChallenge(challenge(null));
        when(versions.findById(PLAN)).thenReturn(Optional.of(plan()));
        var binding = binding();
        when(projections.findByPlanVersionIdOrderByItemId(PLAN)).thenReturn(List.of(binding));
        var draftRequest = new GradingPlanViews.PromptDraftRequest(emptyDocument());
        var simulationRequest = new GradingPlanSimulationViews.Request(emptyDocument(), List.of());

        assertThat(prompts.previews(CHALLENGE, CREATOR, PLAN)).hasSize(1);
        assertThat(drafts.previews(CHALLENGE, CREATOR, draftRequest)).isEmpty();
        assertThatThrownBy(() -> simulation.simulate(CHALLENGE, CREATOR, simulationRequest))
                .isInstanceOf(IllegalStateException.class).hasMessage(REACHED_NORMALIZATION);
        for (String caller : List.of(CO_TEACHER, READ_ONLY_TEACHER)) {
            assertThatThrownBy(() -> prompts.previews(CHALLENGE, caller, PLAN))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> drafts.previews(CHALLENGE, caller, draftRequest))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> simulation.simulate(CHALLENGE, caller, simulationRequest))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
        }
    }

    @Test
    void aTeacherOfTheCohortReadsThePlanPromptsAndTheReadOnlyTeacherToo() {
        var binding = binding();
        when(versions.findById(PLAN)).thenReturn(Optional.of(plan()));
        when(projections.findByPlanVersionIdOrderByItemId(PLAN)).thenReturn(List.of(binding));

        assertThat(prompts.previews(CHALLENGE, CO_TEACHER, PLAN)).hasSize(1);
        assertThat(prompts.previews(CHALLENGE, READ_ONLY_TEACHER, PLAN)).hasSize(1);
    }

    @Test
    void aProfessorOfTheCohortApprovesPlanPromptsAndTheReadOnlyTeacherIsForbiddenToApprove() {
        when(versions.findById(PLAN)).thenReturn(Optional.of(plan()));
        var binding = binding();
        when(projections.findByPlanVersionIdAndItemId(PLAN, ITEM)).thenReturn(Optional.of(binding));
        var request = new LlmGradingPromptApprovalRequest(RUBRIC, "0".repeat(64));

        assertThat(prompts.approve(CHALLENGE, CO_TEACHER, PLAN, ITEM, request).itemId()).isEqualTo(ITEM);
        verify(review).approve(CHALLENGE, CO_TEACHER, request);

        assertThatThrownBy(() -> prompts.approve(CHALLENGE, READ_ONLY_TEACHER, PLAN, ITEM, request))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> prompts.approve(CHALLENGE, STRANGER, PLAN, ITEM, request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> prompts.approve(CHALLENGE, CREATOR, PLAN, ITEM, request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(review, never()).approve(CHALLENGE, READ_ONLY_TEACHER, request);
    }

    @Test
    void aTeacherOfTheCohortReadsThePromptDraftAndAStrangerGetsNotFound() {
        var request = new GradingPlanViews.PromptDraftRequest(emptyDocument());

        assertThat(drafts.previews(CHALLENGE, CO_TEACHER, request)).isEmpty();
        assertThat(drafts.previews(CHALLENGE, READ_ONLY_TEACHER, request)).isEmpty();
        assertThatThrownBy(() -> drafts.previews(CHALLENGE, STRANGER, request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> drafts.previews(CHALLENGE, CREATOR, request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aTeacherOfTheCohortSimulatesThePlanAndAStrangerGetsNotFound() {
        var request = new GradingPlanSimulationViews.Request(emptyDocument(), List.of());

        assertThatThrownBy(() -> simulation.simulate(CHALLENGE, CO_TEACHER, request))
                .isInstanceOf(IllegalStateException.class).hasMessage(REACHED_NORMALIZATION);
        assertThatThrownBy(() -> simulation.simulate(CHALLENGE, READ_ONLY_TEACHER, request))
                .isInstanceOf(IllegalStateException.class).hasMessage(REACHED_NORMALIZATION);
        assertThatThrownBy(() -> simulation.simulate(CHALLENGE, STRANGER, request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    private void teach(String userId, TeachingRole role) {
        when(memberships.teachingMembershipOf(COHORT, userId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, userId, role)));
    }

    private void givenChallenge(PracticalChallengeEntity challenge) {
        when(challenges.findByIdWithType(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findById(CHALLENGE)).thenReturn(Optional.of(challenge));
        when(challenges.findByIdForReferenceUpdate(CHALLENGE)).thenReturn(Optional.of(challenge));
    }

    private static PracticalChallengeEntity challenge(String courseCohortId) {
        return PracticalChallengeEntity.builder().id(CHALLENGE).userCreatorId(CREATOR)
                .courseCohortId(courseCohortId).build();
    }

    private static GradingPlanVersionEntity plan() {
        return new GradingPlanVersionEntity(PLAN, CHALLENGE, 1, "{}", "hash", CREATOR, "policy");
    }

    private static GradingPlanLlmProjectionEntity binding() {
        var binding = mock(GradingPlanLlmProjectionEntity.class);
        when(binding.getItemId()).thenReturn(ITEM);
        when(binding.getLlmGradingVersionId()).thenReturn(RUBRIC);
        return binding;
    }

    private static GradingPlanViews.WriteRequest writeRequest() {
        return new GradingPlanViews.WriteRequest(UUID.randomUUID(), emptyDocument());
    }

    /** A document with no items: it is never validated here, only passed to the services after the access check. */
    private static GradingPlanDocument emptyDocument() {
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(60), List.of(), List.of(), null);
    }
}
