package ar.edu.utn.frc.tup.p4.engine.rubric;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultGradingRubricTest {

    @Test
    void providesAValidEditableStartingPointWithEvidenceBasedInstructions() {
        var rubric = DefaultGradingRubric.create();

        assertThat(rubric.criteria()).extracting(GradingRubric.Criterion::id)
                .containsExactly("functional_correctness", "code_quality");
        assertThat(rubric.criteria()).extracting(GradingRubric.Criterion::weight)
                .containsExactly(new BigDecimal("70"), new BigDecimal("30"));
        assertThat(rubric.instructionSections()).extracting(GradingRubric.InstructionSection::id)
                .containsExactly("execution_evidence", "partial_credit", "feedback");
        assertThat(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION).isEqualTo("practical-grading-v6");
    }

    @Test
    void customizingTheTemplateDoesNotModifyTheDefaultOrAnEarlierVersion() {
        var original = DefaultGradingRubric.create();
        var sections = new ArrayList<>(original.instructionSections());
        sections.add(new GradingRubric.InstructionSection("course_rules", "Course rules", "Penalize swallowed exceptions."));
        var custom = new GradingRubric(List.of(
                new GradingRubric.Criterion("error_handling", "Error handling", "Evaluate exception handling.", new BigDecimal("100"))),
                sections);

        assertThat(custom.criteria()).extracting(GradingRubric.Criterion::id).containsExactly("error_handling");
        assertThat(custom.instructionSections()).hasSize(4);
        assertThat(original.instructionSections()).hasSize(3);
        assertThat(DefaultGradingRubric.create()).isEqualTo(original);
    }
}
