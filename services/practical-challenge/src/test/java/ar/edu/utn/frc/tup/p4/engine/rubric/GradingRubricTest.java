package ar.edu.utn.frc.tup.p4.engine.rubric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingRubricTest {

    @Test
    void acceptsCustomCriteriaWithExactDecimalWeightsAndPreservesOrder() {
        var criteria = List.of(criterion("error_handling", "33.33"), criterion("design", "66.670"));

        var rubric = new GradingRubric(criteria, List.of());

        assertThat(rubric.criteria()).containsExactlyElementsOf(criteria);
        assertThat(rubric.instructionSections()).isEmpty();
    }

    @Test
    void copiesListsAndDoesNotExposeMutableCollections() {
        var criteria = new ArrayList<>(List.of(criterion("design", "100")));
        var sections = new ArrayList<>(List.of(section("feedback")));
        var rubric = new GradingRubric(criteria, sections);
        criteria.clear();
        sections.clear();

        assertThat(rubric.criteria()).hasSize(1);
        assertThat(rubric.instructionSections()).hasSize(1);
        assertThatThrownBy(() -> rubric.criteria().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rubric.instructionSections().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void requiresNonemptyCriteriaAndExplicitInstructionSections() {
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(null, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(List.of(), List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(List.of(criterion("design", "100")), null));
    }

    @Test
    void rejectsNullEntriesAndDuplicateIdsInEachCollection() {
        var criterion = criterion("design", "50");
        var section = section("feedback");

        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(Arrays.asList(criterion, null), List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(List.of(criterion, criterion), List.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubric(List.of(criterion("design", "100")), Arrays.asList(section, null)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubric(List.of(criterion("design", "100")), List.of(section, section)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"99.99", "100.01"})
    void rejectsTotalsThatAreNotExactlyOneHundred(String total) {
        String half = new BigDecimal(total).divide(BigDecimal.valueOf(2)).toPlainString();
        var criteria = List.of(criterion("design", half), criterion("testing", half));

        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric(criteria, List.of()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "100.001"})
    void rejectsInvalidIndividualWeights(String weight) {
        assertThatIllegalArgumentException().isThrownBy(() -> criterion("design", weight));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "CamelCase", "has-dashes", "_leading", "trailing_", "double__underscore", "1number"})
    void requiresStableSnakeCaseIds(String id) {
        assertThatIllegalArgumentException().isThrownBy(() -> criterion(id, "100"));
        assertThatIllegalArgumentException().isThrownBy(() -> section(id));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void requiresCriterionAndInstructionText(String text) {
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric.Criterion("design", text, "Description", BigDecimal.ONE));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric.Criterion("design", "Design", text, BigDecimal.ONE));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric.InstructionSection("feedback", text, "Content"));
        assertThatIllegalArgumentException().isThrownBy(() -> new GradingRubric.InstructionSection("feedback", "Feedback", text));
    }

    @Test
    void keepsTeacherInstructionsVerbatimAndAllowsIdsInSeparateNamespaces() {
        String content = "  Explain the evidence.\n  Do not rewrite the solution.\n";
        var section = new GradingRubric.InstructionSection("design", "Guidance", content);
        var rubric = new GradingRubric(List.of(criterion("design", "100")), List.of(section));

        assertThat(rubric.instructionSections().getFirst().content()).isEqualTo(content);
    }

    private static GradingRubric.Criterion criterion(String id, String weight) {
        return new GradingRubric.Criterion(id, "Criterion", "Description", weight == null ? null : new BigDecimal(weight));
    }

    private static GradingRubric.InstructionSection section(String id) {
        return new GradingRubric.InstructionSection(id, "Instructions", "Explain the observed evidence.");
    }

    @Test
    void customPlatformInstructionsAreOptionalAndBounded() {
        var criteria = List.of(new GradingRubric.Criterion("clarity", "Clarity", "Assess naming.", BigDecimal.valueOf(100)));
        assertThat(new GradingRubric(criteria, List.of()).platformInstructions()).isNull();
        assertThat(new GradingRubric(criteria, List.of(), "Grade only the criteria.").platformInstructions())
                .isEqualTo("Grade only the criteria.");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new GradingRubric(criteria, List.of(), "  "))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new GradingRubric(criteria, List.of(),
                        "x".repeat(GradingRubric.MAX_PLATFORM_INSTRUCTIONS + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
