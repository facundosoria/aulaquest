package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Derives private prompts; only the plan owns global weights. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class GradingPlanProjectionService {
    /** Existing immutable rubric codec. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Shares the legacy allocator under the challenge write lock. */
    private final LlmGradingVersionJpaRepository rubrics;
    /** Insert-only content and binding writes. */
    private final EntityManager em;

    /**
     * Allocates all LLM item projections inside the authoring transaction.
     * @param plan newly persisted plan under its challenge lock
     * @param document normalized immutable content
     */
    public void create(GradingPlanVersionEntity plan, GradingPlanDocument document) {
        List<GradingRubric.InstructionSection> instructions = document.instructionSections().stream()
                .map(section -> new GradingRubric.InstructionSection(section.sectionId(), section.title(), section.content())).toList();
        document.items().stream().filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .forEach(item -> createItem(plan, item, instructions, document.promptInstructions()));
    }

    private void createItem(GradingPlanVersionEntity plan, GradingPlanDocument.Item item,
            List<GradingRubric.InstructionSection> instructions, String promptInstructions) {
        var configuration = item.configuration();
        var rubric = new GradingRubric(List.of(new GradingRubric.Criterion(item.itemId(), configuration.label(),
                configuration.description(), BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE))), instructions, promptInstructions);
        String content = JSON.writeValueAsString(rubric);
        var existing = rubrics.findFirstByPracticalChallengeIdAndPromptTemplateVersionAndRubricContentOrderByVersionDesc(
                plan.getChallengeId(), DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, content);
        UUID identity = existing.map(LlmGradingVersionEntity::getId).orElseGet(() -> allocate(plan, content));
        em.persist(new GradingPlanLlmProjectionEntity(plan, item.itemId(), identity));
    }

    private UUID allocate(GradingPlanVersionEntity plan, String content) {
        int number = rubrics.findFirstByPracticalChallengeIdOrderByVersionDesc(plan.getChallengeId())
                .map(previous -> Math.incrementExact(previous.getVersion())).orElse(1);
        UUID identity = UUID.randomUUID();
        em.persist(LlmGradingVersionEntity.builder().id(identity).practicalChallengeId(plan.getChallengeId()).version(number)
                .promptTemplateVersion(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION).rubricContent(content)
                .createdAt(plan.getCreatedAt()).build());
        em.flush();
        return identity;
    }
}
