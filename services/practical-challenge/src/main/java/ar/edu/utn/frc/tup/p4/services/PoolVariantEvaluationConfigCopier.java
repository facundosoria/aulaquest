package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Gives a new pool variant the evaluation configuration of its base: the selected profile, the LLM rubrics, the
 * active grading plan (or its candidate), the prompt approvals that are still current and the evaluator.
 *
 * <p>Everything is copied as new immutable rows owned by the variant, so the base is never changed. The copy
 * runs inside the transaction that inserts the variant, under the base's pessimistic lock. A preset profile is
 * only referenced, since presets are shared by every challenge. The approval of an LLM rubric is copied only
 * while the base's approval is current, and the copy keeps the original approver and instant; without it the
 * variant does not evaluate with the LLM. Bug-fix and refactoring baselines, reference solutions, inline grading
 * versions, previews and the template ledger are not copied.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PoolVariantEvaluationConfigCopier {

    /** Technical name prefix of a profile owned by one challenge. */
    private static final String CHALLENGE_PROFILE_PREFIX = "challenge-";

    /** First version of every row a variant owns. */
    private static final int FIRST_VERSION = 1;

    /** Codec of the stored rubric content, never a wire naming strategy. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Evaluation profiles, for presets, the base's own profile and library profiles. */
    private final EvaluationProfileJpaRepository profiles;

    /** Dimension weights of the profiles that are cloned. */
    private final ProfileDimensionWeightJpaRepository weights;

    /** Immutable LLM rubric versions of the base. */
    private final LlmGradingVersionJpaRepository rubrics;

    /** Carries the prompt approvals over to the cloned rubrics. */
    private final LlmGradingPromptApprovalService approvals;

    /** Saved grading plan versions of the base. */
    private final GradingPlanVersionJpaRepository plans;

    /** Derived items of the saved plan versions. */
    private final GradingPlanItemJpaRepository planItems;

    /** Candidate and active pointers of the base. */
    private final GradingPlanSelectionJpaRepository selections;

    /** Prompt bindings of the saved plan versions. */
    private final GradingPlanLlmProjectionJpaRepository projections;

    /** Activates the cloned plan when all its prompts are approved. */
    private final GradingPlanPromptApprovals planApprovals;

    /** Inserts the cloned plan rows, which are immutable and have no repository of their own. */
    private final EntityManager em;

    /**
     * Copies the evaluation configuration of the base onto a variant that has just been inserted. A base with
     * nothing configured leaves the variant with the defaults.
     * @param base the locked pool base, read in the same transaction
     * @param variant the variant row, already inserted in this transaction
     * @throws IllegalStateException when the base refers to a rubric or profile that does not exist
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void copy(PracticalChallengeEntity base, PracticalChallengeEntity variant) {
        copyProfile(base, variant);
        Optional<GradingPlanVersionEntity> sourcePlan = sourcePlanOf(base);
        Map<UUID, RubricCopy> copies = copyRubrics(base, variant, rubricSourcesOf(base, sourcePlan));
        sourcePlan.ifPresent(source -> copyPlan(source, variant, copies));
        copyEvaluator(base, variant, copies.get(base.getLlmGradingVersionId()));
    }

    /**
     * Re-points a preset, or clones a profile the base owns or a library profile, as a profile of the variant.
     * @param base the pool base
     * @param variant the variant receiving the profile
     */
    private void copyProfile(PracticalChallengeEntity base, PracticalChallengeEntity variant) {
        if (base.getEvaluationProfileId() == null) {
            return;
        }
        EvaluationProfileEntity source = profiles.findById(base.getEvaluationProfileId())
                .orElseThrow(() -> new IllegalStateException("The evaluation profile of the pool base is missing"));
        if (source.getOwnerChallengeId() == null && source.getOwnerProfessorId() == null) {
            variant.selectEvaluationProfile(source);
        } else if (base.getId().equals(source.getOwnerChallengeId()) || source.getOwnerProfessorId() != null) {
            variant.selectEvaluationProfile(cloneProfile(source, variant));
        }
    }

    private EvaluationProfileEntity cloneProfile(EvaluationProfileEntity source, PracticalChallengeEntity variant) {
        EvaluationProfileEntity clone = profiles.saveAndFlush(EvaluationProfileEntity.builder()
                .name(CHALLENGE_PROFILE_PREFIX + variant.getId()).version(FIRST_VERSION)
                .correctnessThreshold(source.getCorrectnessThreshold()).language(source.getLanguage())
                .sandboxImageId(source.getSandboxImageId()).active(true).ownerChallengeId(variant.getId())
                .baseProfileId(source.getBaseProfileId()).styleChecks(source.getStyleChecks()).build());
        for (ProfileDimensionWeightEntity weight : weights.findAllByEvaluationProfileId(source.getId())) {
            weights.save(ProfileDimensionWeightEntity.builder().evaluationProfile(clone)
                    .dimension(weight.getDimension()).weight(weight.getWeight()).params(weight.getParams()).build());
        }
        return clone;
    }

    /**
     * The plan the variant starts with: the base's active version, or its candidate when none is active yet.
     * @param base the pool base
     * @return the saved version to clone, empty when the base has no plan
     */
    private Optional<GradingPlanVersionEntity> sourcePlanOf(PracticalChallengeEntity base) {
        return selections.findById(base.getId())
                .map(selection -> selection.getActiveVersionId() != null
                        ? selection.getActiveVersionId() : selection.getCandidateVersionId())
                .flatMap(plans::findById)
                .filter(plan -> base.getId().equals(plan.getChallengeId()));
    }

    /**
     * The base rubrics the variant needs: the selected one, then every one the plan to clone is bound to.
     * @param base the pool base
     * @param sourcePlan the plan to clone, if any
     * @return the distinct source rubric identities, the selected one first
     */
    private List<UUID> rubricSourcesOf(PracticalChallengeEntity base, Optional<GradingPlanVersionEntity> sourcePlan) {
        Set<UUID> sources = new LinkedHashSet<>();
        if (base.getLlmGradingVersionId() != null) {
            sources.add(base.getLlmGradingVersionId());
        }
        sourcePlan.ifPresent(plan -> projections.findByPlanVersionIdOrderByItemId(plan.getId())
                .forEach(binding -> sources.add(binding.getLlmGradingVersionId())));
        return new ArrayList<>(sources);
    }

    /**
     * Clones each source rubric as a new version of the variant, numbered from 1 in order, and inherits its
     * approval when the base's approval is current.
     * @param base the pool base that owns the sources
     * @param variant the variant that owns the clones
     * @param sources the source rubric identities
     * @return the clone and whether its approval was inherited, keyed by source identity
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private Map<UUID, RubricCopy> copyRubrics(PracticalChallengeEntity base, PracticalChallengeEntity variant,
            List<UUID> sources) {
        Map<UUID, RubricCopy> copies = new LinkedHashMap<>();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (int index = 0; index < sources.size(); index++) {
            UUID sourceId = sources.get(index);
            LlmGradingVersionEntity source = rubrics.findByIdAndPracticalChallengeId(sourceId, base.getId())
                    .orElseThrow(() -> new IllegalStateException("The LLM rubric of the pool base is missing"));
            LlmGradingVersionEntity clone = rubrics.saveAndFlush(LlmGradingVersionEntity.builder()
                    .id(UUID.randomUUID()).practicalChallengeId(variant.getId()).version(index + FIRST_VERSION)
                    .promptTemplateVersion(source.getPromptTemplateVersion()).rubricContent(source.getRubricContent())
                    .createdAt(now).build());
            boolean inherited = approvals.inheritApproval(versionOf(source), versionOf(clone));
            copies.put(sourceId, new RubricCopy(clone, inherited));
        }
        return copies;
    }

    private static GradingRubricVersion versionOf(LlmGradingVersionEntity rubric) {
        return new GradingRubricVersion(rubric.getId(), rubric.getPracticalChallengeId(), rubric.getVersion(),
                rubric.getPromptTemplateVersion(), JSON.readValue(rubric.getRubricContent(), GradingRubric.class));
    }

    /**
     * Inserts the plan version, its items and its prompt bindings for the variant, then makes it the candidate
     * and activates it when every prompt is approved.
     * @param source the saved plan version of the base
     * @param variant the variant owning the copy
     * @param copies the cloned rubrics, keyed by source identity
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private void copyPlan(GradingPlanVersionEntity source, PracticalChallengeEntity variant,
            Map<UUID, RubricCopy> copies) {
        var plan = new GradingPlanVersionEntity(UUID.randomUUID(), variant.getId(), FIRST_VERSION,
                source.getDocumentContent(), source.getContentHash(), source.getCreatedBy(),
                source.getAdapterPolicyVersion());
        em.persist(plan);
        for (GradingPlanItemEntity item : planItems.findByPlanVersionId(source.getId())) {
            em.persist(new GradingPlanItemEntity(plan.getId(), item));
        }
        em.flush();
        for (GradingPlanLlmProjectionEntity binding : projections.findByPlanVersionIdOrderByItemId(source.getId())) {
            UUID rubric = copies.get(binding.getLlmGradingVersionId()).rubric().getId();
            em.persist(new GradingPlanLlmProjectionEntity(plan, binding.getItemId(), rubric));
        }
        em.flush();
        var selection = new GradingPlanSelectionEntity(variant.getId(), plan.getId());
        em.persist(selection);
        planApprovals.activateCandidateIfRunnable(selection);
        em.flush();
    }

    /**
     * Selects the cloned rubric of the base's selected one. The variant evaluates with the LLM only when the base
     * does and the approval of that rubric was inherited; otherwise it keeps the internal evaluator.
     * @param base the pool base
     * @param variant the variant to configure
     * @param selected the clone of the base's selected rubric, null when the base has none
     */
    private static void copyEvaluator(PracticalChallengeEntity base, PracticalChallengeEntity variant,
            RubricCopy selected) {
        if (selected == null) {
            return;
        }
        variant.selectLlmGradingVersion(selected.rubric());
        boolean llm = base.getGradingEvaluator() == GradingEvaluator.LLM && selected.inherited();
        variant.selectGradingEvaluator(llm ? GradingEvaluator.LLM : GradingEvaluator.INTERNAL);
    }

    /**
     * A cloned rubric and whether the approval of its source carried over to it.
     * @param rubric the rubric owned by the variant
     * @param inherited true when the approval was inherited
     */
    private record RubricCopy(LlmGradingVersionEntity rubric, boolean inherited) {
    }
}
