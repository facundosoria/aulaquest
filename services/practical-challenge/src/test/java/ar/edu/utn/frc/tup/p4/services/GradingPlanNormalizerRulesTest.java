package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The structural rules that turn an authored grading plan into its stored, normalised form. */
class GradingPlanNormalizerRulesTest {

    private static final ProgrammingLanguage JAVA = ProgrammingLanguage.JAVA;

    private Validator validator;
    private ToolchainRegistry toolchains;
    private StaticAnalyzerRegistry analyzers;
    private GradingPlanNormalizer normalizer;

    @BeforeEach
    void setUp() {
        validator = mock(Validator.class);
        when(validator.validate(any(GradingPlanDocument.class))).thenReturn(Set.of());
        toolchains = mock(ToolchainRegistry.class);
        when(toolchains.isEnabled(JAVA)).thenReturn(true);
        analyzers = mock(StaticAnalyzerRegistry.class);
        when(analyzers.applicableDimensionsOf(JAVA)).thenReturn(List.of("correctness", "complexity", "style"));
        when(analyzers.styleChecksOf(JAVA)).thenReturn(Set.of(StyleCheck.NAMING, StyleCheck.LONG_METHOD,
                StyleCheck.UNUSED_CODE));
        when(analyzers.defaultStyleChecksOf(JAVA)).thenReturn(new LinkedHashSet<>(
                List.of(StyleCheck.UNUSED_CODE, StyleCheck.NAMING)));
        normalizer = new GradingPlanNormalizer(mock(CriteriaCatalog.class), mock(RubricValidator.class),
                mock(RubricCodec.class), toolchains, analyzers, validator);
    }

    // ---- document level ------------------------------------------------------------------------

    @Test
    void refusesAMissingDocumentAnInvalidOneOrOneWhoseLanguageIsDisabled() {
        assertInvalid(null);

        @SuppressWarnings("unchecked")
        ConstraintViolation<GradingPlanDocument> violation = mock(ConstraintViolation.class);
        GradingPlanDocument invalid = plan(dimension("CORRECTNESS", Map.of()));
        when(validator.validate(invalid)).thenReturn(Set.of(violation));
        assertInvalid(invalid);

        when(toolchains.isEnabled(JAVA)).thenReturn(false);
        assertInvalid(plan(dimension("CORRECTNESS", Map.of())));
    }

    @Test
    void refusesTheSameReferenceTwiceButAcceptsTheSameReferenceUnderAnotherSource() {
        GradingPlanDocument.Item first = dimension("CORRECTNESS", Map.of());
        GradingPlanDocument.Item duplicate = new GradingPlanDocument.Item("other", first.source(), first.refType(),
                first.refId(), BigDecimal.TEN, 2, null, first.configuration());

        assertInvalid(plan(first, duplicate));
    }

    @Test
    void scalesWeightsMinimumsAndTheThresholdToTwoDecimalsAndKeepsTheOrder() {
        GradingPlanDocument.Item withMinimum = new GradingPlanDocument.Item("a", GradingPlan.Source.DETERMINISTIC,
                ReferenceType.DIMENSION, "CORRECTNESS", new BigDecimal("40"), 1, new BigDecimal("5"),
                new GradingPlanDocument.Configuration("", "", Map.of()));
        GradingPlanDocument.Item without = new GradingPlanDocument.Item("b", GradingPlan.Source.DETERMINISTIC,
                ReferenceType.DIMENSION, "COMPLEXITY", new BigDecimal("60"), 2, null,
                new GradingPlanDocument.Configuration("", "", Map.of()));

        GradingPlanDocument normalized = normalizer.normalize(plan(withMinimum, without));

        assertThat(normalized.schemaVersion()).isEqualTo(1);
        assertThat(normalized.passingThreshold()).isEqualByComparingTo("60").extracting(BigDecimal::scale)
                .isEqualTo(2);
        assertThat(normalized.items()).extracting(GradingPlanDocument.Item::itemId).containsExactly("a", "b");
        assertThat(normalized.items().get(0).weight().scale()).isEqualTo(2);
        assertThat(normalized.items().get(0).minimum()).isEqualByComparingTo("5");
        assertThat(normalized.items().get(0).minimum().scale()).isEqualTo(2);
        assertThat(normalized.items().get(1).minimum()).isNull();
        assertThat(normalized.items().get(0).priority()).isEqualTo(1);
    }

    // ---- LLM criteria --------------------------------------------------------------------------

    @Test
    void keepsAnLlmCriterionLabelAndDescriptionWithoutParameters() {
        GradingPlanDocument.Item llm = llm("quality", "quality", "Quality", "How good", Map.of());

        GradingPlanDocument.Configuration configuration = normalizer.normalize(plan(llm)).items().get(0)
                .configuration();

        assertThat(configuration.label()).isEqualTo("Quality");
        assertThat(configuration.description()).isEqualTo("How good");
        assertThat(configuration.params()).isEmpty();
    }

    @Test
    void acceptsAnLlmCriterionWithNullParameters() {
        GradingPlanDocument.Item llm = llm("quality", "quality", "Quality", "How good", null);

        assertThat(normalizer.normalize(plan(llm)).items()).hasSize(1);
    }

    @Test
    void refusesAnLlmCriterionWithTheWrongReferenceTypeAnotherIdOrParameters() {
        assertInvalid(plan(new GradingPlanDocument.Item("quality", GradingPlan.Source.NON_DETERMINISTIC,
                ReferenceType.DIMENSION, "quality", BigDecimal.TEN, 1, null,
                new GradingPlanDocument.Configuration("Q", "D", Map.of()))));
        assertInvalid(plan(llm("quality", "other", "Q", "D", Map.of())));
        assertInvalid(plan(llm("quality", "quality", "Q", "D", Map.of("k", "v"))));
    }

    @Test
    void refusesADeterministicItemOfALlmReferenceType() {
        assertInvalid(plan(new GradingPlanDocument.Item("quality", GradingPlan.Source.DETERMINISTIC,
                ReferenceType.LLM_CRITERION, "quality", BigDecimal.TEN, 1, null,
                new GradingPlanDocument.Configuration("Q", "D", Map.of()))));
    }

    @Test
    void refusesACatalogCriterionTheCatalogDoesNotKnow() {
        assertInvalid(plan(new GradingPlanDocument.Item("x", GradingPlan.Source.DETERMINISTIC,
                ReferenceType.CATALOG_CRITERION, "UNKNOWN_CHECK", BigDecimal.TEN, 1, null,
                new GradingPlanDocument.Configuration("", "", Map.of()))));
    }

    // ---- dimensions ----------------------------------------------------------------------------

    @Test
    void describesAnApplicableDimensionWithoutParameters() {
        GradingPlanDocument.Configuration correctness = normalizer.normalize(
                plan(dimension("CORRECTNESS", Map.of()))).items().get(0).configuration();
        GradingPlanDocument.Configuration complexity = normalizer.normalize(
                plan(dimension("COMPLEXITY", null))).items().get(0).configuration();

        assertThat(correctness.label()).isEqualTo("CORRECTNESS");
        assertThat(correctness.description()).isEqualTo("Existing correctness measurement.");
        assertThat(correctness.params()).isEmpty();
        assertThat(complexity.description()).isEqualTo("Existing complexity measurement.");
    }

    @Test
    void refusesAnUnknownOrNotApplicableDimensionOrOneWithParameters() {
        assertInvalid(plan(dimension("SECURITY", Map.of())));
        assertInvalid(plan(dimension("correctness", Map.of())));
        assertInvalid(plan(dimension("CORRECTNESS", Map.of("k", "v"))));
        when(analyzers.applicableDimensionsOf(JAVA)).thenReturn(List.of("correctness"));
        assertInvalid(plan(dimension("COMPLEXITY", Map.of())));
    }

    @Test
    void keepsTheExplicitStyleChecksDistinctAndSorted() {
        GradingPlanDocument.Configuration style = normalizer.normalize(plan(dimension("STYLE",
                Map.of("style_checks", List.of("NAMING", "LONG_METHOD", "NAMING"))))).items().get(0).configuration();

        assertThat(style.label()).isEqualTo("STYLE");
        assertThat(style.description()).isEqualTo("Existing configured style checks.");
        assertThat(style.params()).containsEntry("style_checks", List.of("LONG_METHOD", "NAMING"));
    }

    @Test
    void usesTheSortedDefaultStyleChecksWhenNoneAreGiven() {
        GradingPlanDocument.Configuration style = normalizer.normalize(plan(dimension("STYLE", Map.of())))
                .items().get(0).configuration();

        assertThat(style.params()).containsEntry("style_checks", List.of("NAMING", "UNUSED_CODE"));
    }

    @Test
    void refusesStyleWhenItHasNoDefaultChecksToFallBackOn() {
        when(analyzers.defaultStyleChecksOf(JAVA)).thenReturn(Set.of());

        assertInvalid(plan(dimension("STYLE", Map.of())));
    }

    @Test
    void refusesStyleParametersOtherThanTheStyleChecks() {
        assertInvalid(plan(dimension("STYLE", Map.of("other", "x"))));
        assertInvalid(plan(dimension("STYLE", Map.of("style_checks", List.of("NAMING"), "other", "x"))));
    }

    @Test
    void refusesStyleChecksThatAreEmptyNotAListNotStringsOrNotSupported() {
        assertInvalid(plan(dimension("STYLE", Map.of("style_checks", List.of()))));
        assertInvalid(plan(dimension("STYLE", Map.of("style_checks", "NAMING"))));
        assertInvalid(plan(dimension("STYLE", Map.of("style_checks", Arrays.asList("NAMING", 7)))));
        assertInvalid(plan(dimension("STYLE", Map.of("style_checks", List.of("NAMING", "DUPLICATE_LITERAL")))));
    }

    // ---- helpers -------------------------------------------------------------------------------

    private void assertInvalid(GradingPlanDocument document) {
        assertThatThrownBy(() -> normalizer.normalize(document)).isInstanceOf(InvalidEvaluationRubricException.class);
    }

    private static GradingPlanDocument plan(GradingPlanDocument.Item... items) {
        return new GradingPlanDocument(1, JAVA, new BigDecimal("60"), List.of(items), List.of());
    }

    private static GradingPlanDocument.Item dimension(String refId, Map<String, Object> params) {
        return new GradingPlanDocument.Item("item_" + refId.toLowerCase(java.util.Locale.ROOT),
                GradingPlan.Source.DETERMINISTIC,
                ReferenceType.DIMENSION, refId, new BigDecimal("100"), 1, null,
                new GradingPlanDocument.Configuration("", "", params));
    }

    private static GradingPlanDocument.Item llm(String itemId, String refId, String label, String description,
            Map<String, Object> params) {
        return new GradingPlanDocument.Item(itemId, GradingPlan.Source.NON_DETERMINISTIC,
                ReferenceType.LLM_CRITERION, refId, new BigDecimal("100"), 1, null,
                new GradingPlanDocument.Configuration(label, description, params));
    }
}
