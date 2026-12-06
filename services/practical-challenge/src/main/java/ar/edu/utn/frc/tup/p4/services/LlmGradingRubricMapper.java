package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.LlmGradingCriteriaResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import org.springframework.stereotype.Component;

import java.util.List;

/** Explicit wire/domain mapping that keeps student criteria separate from private instructions. */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.PreserveStackTrace"})
public class LlmGradingRubricMapper {

    /**
     * Validates all content before it can become an immutable version.
     * @param request complete teacher content
     * @return validated rubric
     */
    @SuppressWarnings("PMD.PreserveStackTrace")
    public GradingRubric toDomain(LlmGradingRubricRequest request) {
        if (request == null || request.criteria() == null || request.instructionSections() == null) {
            throw new InvalidEvaluationRubricException("Criteria and instruction_sections must be provided");
        }
        try {
            return new GradingRubric(request.criteria().stream().map(value -> value == null ? null
                    : new GradingRubric.Criterion(value.criterionId(), value.label(), value.description(), value.weight())).toList(),
                    request.instructionSections().stream().map(value -> value == null ? null
                            : new GradingRubric.InstructionSection(value.sectionId(), value.title(), value.content())).toList());
        } catch (IllegalArgumentException invalid) {
            throw new InvalidEvaluationRubricException(invalid.getMessage());
        }
    }

    /**
     * Provides editable starting content without allocating a version.
     * @return a request that a teacher can customize and submit
     */
    public LlmGradingRubricRequest template() {
        var rubric = DefaultGradingRubric.create();
        return new LlmGradingRubricRequest(criteriaOf(rubric), sectionsOf(rubric));
    }

    /**
     * Builds the complete creator-only response.
     * @param version selected immutable version
     * @return authoring content including private sections
     */
    public LlmGradingRubricResponse authoring(GradingRubricVersion version) {
        return new LlmGradingRubricResponse(version.versionId(), version.challengeId(), version.version(),
                version.promptTemplateVersion(), criteriaOf(version.rubric()), sectionsOf(version.rubric()));
    }

    /**
     * Builds the student-visible shape without traversing or copying private sections.
     * @param version exact current or attempt-pinned rubric
     * @return public criteria and weights only
     */
    public LlmGradingCriteriaResponse criteria(GradingRubricVersion version) {
        return new LlmGradingCriteriaResponse(version.versionId(), version.challengeId(), version.version(), criteriaOf(version.rubric()));
    }

    private static List<LlmGradingRubricRequest.Criterion> criteriaOf(GradingRubric rubric) {
        return rubric.criteria().stream().map(value -> new LlmGradingRubricRequest.Criterion(
                value.id(), value.label(), value.description(), value.weight())).toList();
    }

    private static List<LlmGradingRubricRequest.InstructionSection> sectionsOf(GradingRubric rubric) {
        return rubric.instructionSections().stream().map(value -> new LlmGradingRubricRequest.InstructionSection(
                value.id(), value.title(), value.content())).toList();
    }
}
