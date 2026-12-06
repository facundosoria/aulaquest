package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaScriptStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GradingPlanNormalizerRefactoringTest {

    private GradingPlanNormalizer normalizer;

    @BeforeEach
    void setUp() {
        Validator validator = mock(Validator.class);
        when(validator.validate(any())).thenReturn(java.util.Set.of());
        ToolchainRegistry toolchains = mock(ToolchainRegistry.class);
        when(toolchains.isEnabled(ProgrammingLanguage.JAVASCRIPT)).thenReturn(true);
        normalizer = new GradingPlanNormalizer(mock(CriteriaCatalog.class), mock(RubricValidator.class),
                mock(RubricCodec.class), toolchains, new StaticAnalyzerRegistry(), validator);
        normalizer.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(
                List.of(new JavaScriptStaticAnalyzer())));
    }

    @Test
    void aJavaScriptRefactoringPlanAcceptsComplexityAndStyle() {
        GradingPlanDocument document = document("STYLE", Map.of("style_checks", List.of("NAMING")));

        GradingPlanDocument normalized = normalizer.normalize(document, true);

        assertThat(normalized.items()).singleElement().satisfies(item ->
                assertThat(item.configuration().params()).containsEntry("style_checks", List.of("NAMING")));
    }

    @Test
    void aJavaScriptAlgorithmsPlanKeepsComplexityAndStyleNotApplicable() {
        assertThatThrownBy(() -> normalizer.normalize(document("STYLE", Map.of("style_checks", List.of("NAMING"))),
                false)).isInstanceOf(InvalidEvaluationRubricException.class);
        assertThatThrownBy(() -> normalizer.normalize(document("COMPLEXITY", Map.of()), false))
                .isInstanceOf(InvalidEvaluationRubricException.class);
    }

    private static GradingPlanDocument document(String dimension, Map<String, Object> params) {
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVASCRIPT, BigDecimal.valueOf(60),
                List.of(new GradingPlanDocument.Item("criterion", GradingPlan.Source.DETERMINISTIC,
                        GradingPlanDocument.ReferenceType.DIMENSION, dimension, BigDecimal.valueOf(100), 1,
                        null, new GradingPlanDocument.Configuration("", "", params))),
                List.of());
    }
}
