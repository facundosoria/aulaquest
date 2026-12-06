package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PoolVariantEvaluationConfigCopierTest {

    private static final String BASE = "base-1";
    private static final String VARIANT = "variant-1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final EvaluationProfileJpaRepository profiles = mock(EvaluationProfileJpaRepository.class);
    private final ProfileDimensionWeightJpaRepository weights = mock(ProfileDimensionWeightJpaRepository.class);
    private final LlmGradingVersionJpaRepository rubrics = mock(LlmGradingVersionJpaRepository.class);
    private final LlmGradingPromptApprovalService approvals = mock(LlmGradingPromptApprovalService.class);
    private final GradingPlanVersionJpaRepository plans = mock(GradingPlanVersionJpaRepository.class);
    private final GradingPlanItemJpaRepository planItems = mock(GradingPlanItemJpaRepository.class);
    private final GradingPlanSelectionJpaRepository selections = mock(GradingPlanSelectionJpaRepository.class);
    private final GradingPlanLlmProjectionJpaRepository projections = mock(GradingPlanLlmProjectionJpaRepository.class);
    private final GradingPlanPromptApprovals planApprovals = mock(GradingPlanPromptApprovals.class);
    private final EntityManager em = mock(EntityManager.class);
    private final PoolVariantEvaluationConfigCopier copier = new PoolVariantEvaluationConfigCopier(profiles, weights,
            rubrics, approvals, plans, planItems, selections, projections, planApprovals, em);

    @Test
    void aPresetProfileIsReferencedAndNeverCloned() {
        UUID preset = UUID.randomUUID();
        when(profiles.findById(preset)).thenReturn(Optional.of(profile(preset, null, null, "java-default", null)));
        PracticalChallengeEntity variant = variant();

        copier.copy(base(preset, null, GradingEvaluator.INTERNAL), variant);

        assertThat(variant.getEvaluationProfileId()).isEqualTo(preset);
        assertThat(variant.getEvaluationProfileName()).isEqualTo("java-default");
        verify(profiles, never()).saveAndFlush(any());
        verify(weights, never()).save(any());
    }

    @Test
    void aProfileOwnedByTheBaseIsClonedAsTheVariantsOwnWithItsWeights() {
        UUID own = UUID.randomUUID();
        UUID originalBase = UUID.randomUUID();
        when(profiles.findById(own)).thenReturn(Optional.of(profile(own, BASE, null, "challenge-" + BASE, originalBase)));
        when(weights.findAllByEvaluationProfileId(own)).thenReturn(List.of(weight("CORRECTNESS", 70), weight("STYLE", 30)));
        when(profiles.saveAndFlush(any())).thenAnswer(withGeneratedId());
        PracticalChallengeEntity variant = variant();

        copier.copy(base(own, null, GradingEvaluator.INTERNAL), variant);

        var captor = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).saveAndFlush(captor.capture());
        EvaluationProfileEntity clone = captor.getValue();
        assertThat(clone.getOwnerChallengeId()).isEqualTo(VARIANT);
        assertThat(clone.getOwnerProfessorId()).isNull();
        assertThat(clone.getName()).isEqualTo("challenge-" + VARIANT);
        assertThat(clone.getVersion()).isEqualTo(1);
        assertThat(clone.getBaseProfileId()).isEqualTo(originalBase);
        assertThat(clone.isActive()).isTrue();
        assertThat(variant.getEvaluationProfileId()).isEqualTo(clone.getId());
        assertThat(variant.getEvaluationProfileName()).isEqualTo("challenge-" + VARIANT);

        var weightCaptor = ArgumentCaptor.forClass(ProfileDimensionWeightEntity.class);
        verify(weights, times(2)).save(weightCaptor.capture());
        assertThat(weightCaptor.getAllValues()).allSatisfy(row -> assertThat(row.getEvaluationProfile()).isSameAs(clone));
        assertThat(weightCaptor.getAllValues()).extracting(ProfileDimensionWeightEntity::getDimension)
                .containsExactly("CORRECTNESS", "STYLE");
        assertThat(weightCaptor.getAllValues()).extracting(ProfileDimensionWeightEntity::getWeight)
                .containsExactly(70, 30);
    }

    @Test
    void aLibraryProfileIsClonedBecauseTheVariantMayHaveAnotherCreator() {
        UUID library = UUID.randomUUID();
        when(profiles.findById(library)).thenReturn(Optional.of(profile(library, null, "teacher-1", "library-" + library, null)));
        when(weights.findAllByEvaluationProfileId(library)).thenReturn(List.of(weight("CORRECTNESS", 100)));
        when(profiles.saveAndFlush(any())).thenAnswer(withGeneratedId());
        PracticalChallengeEntity variant = variant();

        copier.copy(base(library, null, GradingEvaluator.INTERNAL), variant);

        var captor = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getOwnerChallengeId()).isEqualTo(VARIANT);
        assertThat(captor.getValue().getOwnerProfessorId()).isNull();
        assertThat(captor.getValue().getLibraryName()).isNull();
        assertThat(variant.getEvaluationProfileId()).isEqualTo(captor.getValue().getId());
        verify(weights).save(any(ProfileDimensionWeightEntity.class));
    }

    @Test
    void theSelectedRubricAndThePlanRubricsAreClonedAsVersionsOneToNAndTheProjectionsRemapped() {
        UUID selected = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        stubBaseRubrics(selected, second, third);
        var sourcePlan = plan(UUID.randomUUID(), BASE, "plan-content");
        stubActivePlan(sourcePlan, List.of(
                new GradingPlanLlmProjectionEntity(sourcePlan, "item-a", second),
                new GradingPlanLlmProjectionEntity(sourcePlan, "item-b", selected),
                new GradingPlanLlmProjectionEntity(sourcePlan, "item-c", third)));
        when(planItems.findByPlanVersionId(sourcePlan.getId())).thenReturn(List.of(mock(GradingPlanItemEntity.class)));
        when(approvals.inheritApproval(any(), any())).thenReturn(true);
        PracticalChallengeEntity variant = variant();

        copier.copy(base(null, selected, GradingEvaluator.LLM), variant);

        var rubricCaptor = ArgumentCaptor.forClass(LlmGradingVersionEntity.class);
        verify(rubrics, times(3)).saveAndFlush(rubricCaptor.capture());
        List<LlmGradingVersionEntity> clones = rubricCaptor.getAllValues();
        assertThat(clones).extracting(LlmGradingVersionEntity::getVersion).containsExactly(1, 2, 3);
        assertThat(clones).allSatisfy(clone -> {
            assertThat(clone.getPracticalChallengeId()).isEqualTo(VARIANT);
            assertThat(clone.getRubricContent()).isEqualTo(rubricContent());
        });
        assertThat(clones).extracting(LlmGradingVersionEntity::getId).doesNotContain(selected, second, third);

        List<GradingPlanLlmProjectionEntity> bindings = persisted(GradingPlanLlmProjectionEntity.class);
        assertThat(bindings).extracting(GradingPlanLlmProjectionEntity::getItemId)
                .containsExactly("item-a", "item-b", "item-c");
        assertThat(bindings).extracting(GradingPlanLlmProjectionEntity::getLlmGradingVersionId)
                .containsExactly(clones.get(1).getId(), clones.get(0).getId(), clones.get(2).getId());
        assertThat(variant.getLlmGradingVersionId()).isEqualTo(clones.get(0).getId());
        verify(approvals, times(3)).inheritApproval(any(), any());
        assertThat(persisted(GradingPlanItemEntity.class)).hasSize(1);
    }

    @Test
    void theActivePlanIsClonedAsVersionOneAndTheCandidateIsActivatedWhenRunnable() {
        UUID activeId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        when(selections.findById(BASE)).thenReturn(Optional.of(selection(BASE, candidateId, activeId)));
        when(plans.findById(activeId)).thenReturn(Optional.of(plan(activeId, BASE, "active-content")));
        when(plans.findById(candidateId)).thenReturn(Optional.of(plan(candidateId, BASE, "candidate-content")));
        when(planApprovals.activateCandidateIfRunnable(any())).thenReturn(true);

        copier.copy(base(null, null, GradingEvaluator.INTERNAL), variant());

        List<GradingPlanVersionEntity> persistedPlans = persisted(GradingPlanVersionEntity.class);
        assertThat(persistedPlans).hasSize(1);
        assertThat(persistedPlans.get(0).getChallengeId()).isEqualTo(VARIANT);
        assertThat(persistedPlans.get(0).getVersion()).isEqualTo(1);
        assertThat(persistedPlans.get(0).getDocumentContent()).isEqualTo("active-content");
        var selectionCaptor = ArgumentCaptor.forClass(GradingPlanSelectionEntity.class);
        verify(planApprovals).activateCandidateIfRunnable(selectionCaptor.capture());
        assertThat(selectionCaptor.getValue().getChallengeId()).isEqualTo(VARIANT);
        assertThat(selectionCaptor.getValue().getCandidateVersionId()).isEqualTo(persistedPlans.get(0).getId());
        verify(plans, never()).findById(candidateId);
    }

    @Test
    void theCandidateIsClonedWhenNoPlanIsActiveYet() {
        UUID candidateId = UUID.randomUUID();
        when(selections.findById(BASE)).thenReturn(Optional.of(selection(BASE, candidateId, null)));
        when(plans.findById(candidateId)).thenReturn(Optional.of(plan(candidateId, BASE, "candidate-content")));

        copier.copy(base(null, null, GradingEvaluator.INTERNAL), variant());

        List<GradingPlanVersionEntity> persistedPlans = persisted(GradingPlanVersionEntity.class);
        assertThat(persistedPlans).hasSize(1);
        assertThat(persistedPlans.get(0).getDocumentContent()).isEqualTo("candidate-content");
        verify(planApprovals).activateCandidateIfRunnable(any());
    }

    @Test
    void aStaleApprovalIsNotInheritedSoTheVariantStaysOnTheInternalEvaluator() {
        UUID selected = UUID.randomUUID();
        stubBaseRubrics(selected);
        when(approvals.inheritApproval(any(), any())).thenReturn(false);
        PracticalChallengeEntity variant = variant();

        copier.copy(base(null, selected, GradingEvaluator.LLM), variant);

        assertThat(variant.getGradingEvaluator()).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(variant.getLlmGradingVersionId()).isNotNull().isNotEqualTo(selected);
    }

    @Test
    void anInternalBaseKeepsTheInternalEvaluatorEvenWhenTheApprovalIsInherited() {
        UUID selected = UUID.randomUUID();
        stubBaseRubrics(selected);
        when(approvals.inheritApproval(any(), any())).thenReturn(true);
        PracticalChallengeEntity variant = variant();

        copier.copy(base(null, selected, GradingEvaluator.INTERNAL), variant);

        assertThat(variant.getGradingEvaluator()).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(variant.getLlmGradingVersionId()).isNotNull();
    }

    @Test
    void anLlmBaseWithAnInheritedApprovalEvaluatesWithTheLlm() {
        UUID selected = UUID.randomUUID();
        stubBaseRubrics(selected);
        when(approvals.inheritApproval(any(), any())).thenReturn(true);
        PracticalChallengeEntity variant = variant();

        copier.copy(base(null, selected, GradingEvaluator.LLM), variant);

        assertThat(variant.getGradingEvaluator()).isEqualTo(GradingEvaluator.LLM);
        assertThat(variant.getLlmGradingVersionId()).isNotNull();
    }

    @Test
    void aBaseWithNothingConfiguredLeavesTheVariantWithTheDefaults() {
        PracticalChallengeEntity variant = variant();

        copier.copy(base(null, null, GradingEvaluator.INTERNAL), variant);

        assertThat(variant.getEvaluationProfileId()).isNull();
        assertThat(variant.getLlmGradingVersionId()).isNull();
        assertThat(variant.getGradingEvaluator()).isEqualTo(GradingEvaluator.INTERNAL);
        verifyNoInteractions(profiles, rubrics, approvals, planApprovals, em, planItems, projections);
    }

    /** Stores the given rubrics as owned by the base, and echoes every save. */
    private void stubBaseRubrics(UUID... ids) {
        for (UUID id : ids) {
            when(rubrics.findByIdAndPracticalChallengeId(id, BASE)).thenReturn(Optional.of(
                    LlmGradingVersionEntity.builder().id(id).practicalChallengeId(BASE).version(1)
                            .promptTemplateVersion(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION)
                            .rubricContent(rubricContent()).createdAt(Instant.now()).build()));
        }
        when(rubrics.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    /** Makes the given plan the active version of the base, with the given prompt bindings. */
    private void stubActivePlan(GradingPlanVersionEntity active, List<GradingPlanLlmProjectionEntity> bindings) {
        when(selections.findById(BASE)).thenReturn(Optional.of(selection(BASE, active.getId(), active.getId())));
        when(plans.findById(active.getId())).thenReturn(Optional.of(active));
        when(projections.findByPlanVersionIdOrderByItemId(active.getId())).thenReturn(bindings);
    }

    /** Every entity of the given type passed to persist, in order. */
    private <T> List<T> persisted(Class<T> type) {
        var captor = ArgumentCaptor.forClass(Object.class);
        verify(em, atLeast(0)).persist(captor.capture());
        return captor.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static GradingPlanVersionEntity plan(UUID id, String challengeId, String content) {
        return new GradingPlanVersionEntity(id, challengeId, 1, content, "a".repeat(64), "teacher-1", "policy-1");
    }

    private static GradingPlanSelectionEntity selection(String challengeId, UUID candidate, UUID active) {
        var selection = new GradingPlanSelectionEntity(challengeId, candidate);
        if (active != null) {
            selection.activate(active);
        }
        return selection;
    }

    private static EvaluationProfileEntity profile(UUID id, String ownerChallengeId, String ownerProfessorId,
            String name, UUID baseProfileId) {
        return EvaluationProfileEntity.builder().id(id).name(name).version(1).language(ProgrammingLanguage.JAVA)
                .active(true).ownerChallengeId(ownerChallengeId).ownerProfessorId(ownerProfessorId)
                .libraryName(ownerProfessorId == null ? null : "My rubric").baseProfileId(baseProfileId).build();
    }

    private static ProfileDimensionWeightEntity weight(String dimension, int value) {
        return ProfileDimensionWeightEntity.builder().dimension(dimension).weight(value).params(null).build();
    }

    private static PracticalChallengeEntity base(UUID profileId, UUID rubricId, GradingEvaluator evaluator) {
        return PracticalChallengeEntity.builder().id(BASE).evaluationProfileId(profileId)
                .llmGradingVersionId(rubricId).gradingEvaluator(evaluator).build();
    }

    private static PracticalChallengeEntity variant() {
        return PracticalChallengeEntity.builder().id(VARIANT).gradingEvaluator(GradingEvaluator.INTERNAL).build();
    }

    private static String rubricContent() {
        return JSON.writeValueAsString(DefaultGradingRubric.create());
    }

    private static Answer<EvaluationProfileEntity> withGeneratedId() {
        return invocation -> {
            EvaluationProfileEntity saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            return saved;
        };
    }
}
