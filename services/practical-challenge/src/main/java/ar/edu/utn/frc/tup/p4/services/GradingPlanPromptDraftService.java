package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Renders the prompts of an unsaved plan so the professor reads them while editing. It writes nothing:
 * no version, projection, approval or inference. The render is the same one the saved projections use,
 * so what is read here is what the saved plan will ask to approve.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPromptDraftService {
    /** Challenge lookup, read only. */
    private final PracticalChallengeJpaRepository challenges;
    /** Course-cohort access rule: a preview is a read, so view is enough. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Staged persisted-parent policy, including for request-only draft rendering. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks without changing isolated service construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Renders one prompt per AI criterion of the draft, in the order of the plan.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may view the challenge
     * @param request unsaved document
     * @return the prompt of each AI criterion; empty when the draft has none
     */
    @Transactional(readOnly = true)
    public List<GradingPlanViews.PromptDraft> previews(String challengeId, String caller,
            GradingPlanViews.PromptDraftRequest request) {
        var challenge = challenges.findById(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        challengeAccess.requireView(challenge, caller);
        var document = request.document();
        List<GradingRubric.InstructionSection> sections = document.instructionSections().stream()
                .map(section -> new GradingRubric.InstructionSection(section.sectionId(), section.title(), section.content()))
                .toList();
        return document.items().stream().filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .map(item -> draft(item, sections, document.promptInstructions())).toList();
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private static GradingPlanViews.PromptDraft draft(ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item item,
            List<GradingRubric.InstructionSection> sections, String promptInstructions) {
        var configuration = item.configuration();
        GradingRubric rubric;
        try {
            rubric = new GradingRubric(List.of(new GradingRubric.Criterion(item.itemId(), configuration.label(),
                    configuration.description(), BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE))), sections,
                    GradingPromptRenderer.storedEditableInstructions(promptInstructions));
        } catch (IllegalArgumentException incomplete) {
            // A criterion still being written has no label or description yet: an ordinary draft state.
            throw new InvalidEvaluationRubricException(
                    "The AI criterion '" + item.itemId() + "' needs a label and a description to preview its prompt",
                    incomplete);
        }
        String platform = GradingPromptRenderer.defaultEditableInstructions();
        return new GradingPlanViews.PromptDraft(item.itemId(), rubric.platformInstructions() == null ? platform
                : GradingPromptRenderer.normalizeEditableInstructions(rubric.platformInstructions()), platform);
    }
}
