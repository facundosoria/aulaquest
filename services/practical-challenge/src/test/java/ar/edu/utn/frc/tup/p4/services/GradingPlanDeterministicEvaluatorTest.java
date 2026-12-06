package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Accepted;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.NotApplicable;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Reason;
import ar.edu.utn.frc.tup.p4.services.GradingPlanDeterministicEvaluator.Unavailable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GradingPlanDeterministicEvaluatorTest {
    private static final List<SourceFile> SOURCES = List.of(SourceFile.builder().path("Main.java").content("class Main {}").build());
    private static final RunnerResult COMPILED = RunnerResult.fromSandbox(null, List.of(), new BigDecimal("80.125"));

    @Test
    void evaluatesOnlyTheSelectedCatalogItemAndPreservesItsUnweightedPrecision() {
        var selected = new AtomicInteger();
        var unselected = new AtomicInteger();
        var catalog = new CriteriaCatalog(List.of(check("selected", input -> {
            selected.incrementAndGet();
            assertThat(input.files()).isEqualTo(SOURCES);
            assertThat(input.params()).containsEntry("threshold", 7);
            return done("66.666666666667");
        }), check("later", input -> { unselected.incrementAndGet(); throw new AssertionError("Must not run"); })));
        var analyzers = mock(StaticAnalyzerRegistry.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, analyzers);
        var first = item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of("threshold", 7));
        var later = item("later", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "later", Map.of());

        assertThat(evaluator.evaluate(document(List.of(first, later)), "selected", SOURCES, COMPILED))
                .isEqualTo(new Accepted(new BigDecimal("66.666666666667")));
        assertThat(selected).hasValue(1);
        assertThat(unselected).hasValue(0);
        verifyNoInteractions(analyzers);
    }

    @Test
    void correctnessReusesWeightedSandboxMeasurementWithoutStaticOrCatalogWork() {
        var catalog = mock(CriteriaCatalog.class);
        var analyzers = mock(StaticAnalyzerRegistry.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, analyzers);
        var document = document(List.of(item("tests", GradingPlanDocument.ReferenceType.DIMENSION, "CORRECTNESS", Map.of())));

        assertThat(evaluator.evaluate(document, "tests", SOURCES, COMPILED)).isEqualTo(new Accepted(new BigDecimal("80.125")));
        assertThat(evaluator.evaluate(document, "tests", SOURCES, RunnerResult.fromSandbox(null, List.of(), null)))
                .isEqualTo(new Unavailable(Reason.EVIDENCE_UNAVAILABLE));
        verifyNoInteractions(catalog, analyzers);
    }

    @Test
    void missingEvidenceAndStudentCompilationFailureNeverInvokeAnyEvaluatorOrProduceZero() {
        var catalog = mock(CriteriaCatalog.class);
        var analyzers = mock(StaticAnalyzerRegistry.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, analyzers);
        var document = document(List.of(item("style", GradingPlanDocument.ReferenceType.DIMENSION, "STYLE", Map.of())));

        assertThat(evaluator.evaluate(document, "style", SOURCES, null)).isEqualTo(new Unavailable(Reason.EVIDENCE_UNAVAILABLE));
        assertThat(evaluator.evaluate(document, "style", SOURCES, RunnerResult.of("Compiler error", List.of())))
                .isEqualTo(new Unavailable(Reason.NO_COMPILE));
        verifyNoInteractions(catalog, analyzers);
    }

    @Test
    void staticEvaluationUsesOnlyOriginallyConfiguredChecksNotCurrentDefaults() {
        var analyzer = mock(StaticAnalyzer.class);
        when(analyzer.language()).thenReturn(ProgrammingLanguage.JAVA);
        when(analyzer.analyze(SOURCES, Set.of(StyleCheck.NAMING))).thenReturn(StaticAnalysisReport.builder()
                .styleScore(new BigDecimal("91.125")).complexityScore(new BigDecimal("50")).build());
        var catalog = mock(CriteriaCatalog.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, new StaticAnalyzerRegistry(List.of(analyzer)));
        var document = document(List.of(item("style", GradingPlanDocument.ReferenceType.DIMENSION, "STYLE",
                Map.of("style_checks", List.of("NAMING")))));

        assertThat(evaluator.evaluate(document, "style", SOURCES, COMPILED)).isEqualTo(new Accepted(new BigDecimal("91.125")));
        verify(analyzer).analyze(SOURCES, Set.of(StyleCheck.NAMING));
        verifyNoInteractions(catalog);
    }

    @ParameterizedTest
    @EnumSource(value = CriterionStatus.class, names = {"PENDING", "ADVISORY_PENDING"})
    void unresolvedCatalogOutcomesNeverBecomeScoresOrRedistributedWeights(CriterionStatus status) {
        var outcome = new CriterionOutcome(status, null, Applicability.APPLICABLE, List.of(), 0,
                List.of(), Map.of(), "test", "1", "PRIVATE_TOOL_ERROR");
        var evaluator = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(check("selected", input -> outcome))),
                new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of())));

        var result = evaluator.evaluate(document, "selected", SOURCES, COMPILED);
        assertThat(result).isInstanceOf(Unavailable.class);
        assertThat(result.toString()).doesNotContain("PRIVATE_TOOL_ERROR");
        Reason expected = status == CriterionStatus.ADVISORY_PENDING
                ? Reason.TEACHER_CONFIRMATION_REQUIRED : Reason.TECHNICAL_FAILURE;
        assertThat(result).isEqualTo(new Unavailable(expected));
    }

    @Test
    void anOutcomeWithNothingToMeasureIsNotApplicableWithoutAScoreOrTheToolText() {
        var outcome = CriterionOutcome.notApplicable("PRIVATE_TOOL_TEXT");
        var evaluator = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(check("selected", input -> outcome))),
                new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of())));

        var result = evaluator.evaluate(document, "selected", SOURCES, COMPILED);

        assertThat(result).isEqualTo(new NotApplicable(NotApplicable.Cause.NOTHING_TO_MEASURE));
        assertThat(result.toString()).doesNotContain("PRIVATE_TOOL_TEXT");
    }

    @Test
    void aLanguageTheCheckDoesNotSupportRemainsAConfigurationReviewNotANotApplicableItem() {
        var unsupported = new CriterionCheck() {
            @Override public CriterionDescriptor descriptor() {
                return new CriterionDescriptor("selected", "selected", "Test criterion.", Category.PROJECT, Importance.MEDIUM,
                        List.of(), List.of(new LanguageSupport(ProgrammingLanguage.JAVA, Applicability.NOT_APPLICABLE, "n/a")));
            }
            @Override public CriterionOutcome evaluate(CheckInput input) { throw new AssertionError("Must not run"); }
        };
        var evaluator = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(unsupported)),
                new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of())));

        assertThat(evaluator.evaluate(document, "selected", SOURCES, COMPILED))
                .isEqualTo(new Unavailable(Reason.LANGUAGE_NOT_APPLICABLE));
    }

    @Test
    void adapterExceptionsAndMissingAdaptersRemainUnresolvedWithoutPrivateDiagnostics() {
        var failing = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(check("selected", input -> {
            throw new IllegalStateException("PRIVATE_TOOL_ERROR");
        }))), new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of())));
        assertThat(failing.evaluate(document, "selected", SOURCES, COMPILED)).isEqualTo(new Unavailable(Reason.TECHNICAL_FAILURE));
        var missing = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of()), new StaticAnalyzerRegistry(List.of()));
        assertThat(missing.evaluate(document, "selected", SOURCES, COMPILED)).isEqualTo(new Unavailable(Reason.ADAPTER_UNAVAILABLE));
    }

    @Test
    void missingStaticAdapterAndCorruptStoredChecksCannotProduceAStudentZero() {
        var missing = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of()), new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("style", GradingPlanDocument.ReferenceType.DIMENSION, "STYLE",
                Map.of("style_checks", List.of("NAMING")))));
        assertThat(missing.evaluate(document, "style", SOURCES, COMPILED)).isEqualTo(new Unavailable(Reason.ADAPTER_UNAVAILABLE));
        var analyzer = mock(StaticAnalyzer.class);
        when(analyzer.language()).thenReturn(ProgrammingLanguage.JAVA);
        var evaluator = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of()), new StaticAnalyzerRegistry(List.of(analyzer)));
        var corrupt = document(List.of(item("style", GradingPlanDocument.ReferenceType.DIMENSION, "STYLE", Map.of())));
        assertThat(evaluator.evaluate(corrupt, "style", SOURCES, COMPILED)).isEqualTo(new Unavailable(Reason.TECHNICAL_FAILURE));
    }

    @Test
    void complexityCanReuseSharedAnalysisWithoutRunningCatalogChecksOrApplyingLegacyCaps() {
        var analyzer = mock(StaticAnalyzer.class);
        when(analyzer.language()).thenReturn(ProgrammingLanguage.JAVA);
        when(analyzer.analyze(SOURCES, Set.of())).thenReturn(StaticAnalysisReport.builder()
                .complexityScore(new BigDecimal("99.125")).styleScore(BigDecimal.ZERO).build());
        var catalog = mock(CriteriaCatalog.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, new StaticAnalyzerRegistry(List.of(analyzer)));
        var document = document(List.of(item("complexity", GradingPlanDocument.ReferenceType.DIMENSION, "COMPLEXITY", Map.of())));
        assertThat(evaluator.evaluate(document, "complexity", SOURCES, COMPILED)).isEqualTo(new Accepted(new BigDecimal("99.125")));
        verifyNoInteractions(catalog);
    }

    @Test
    void invalidMeasurementIsUnresolvedAndRealMeasuredZeroRemainsAccepted() {
        var zero = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(check("selected", input -> done("0")))),
                new StaticAnalyzerRegistry(List.of()));
        var invalid = new GradingPlanDeterministicEvaluator(new CriteriaCatalog(List.of(check("selected", input -> done("101")))),
                new StaticAnalyzerRegistry(List.of()));
        var document = document(List.of(item("selected", GradingPlanDocument.ReferenceType.CATALOG_CRITERION, "selected", Map.of())));
        assertThat(zero.evaluate(document, "selected", SOURCES, COMPILED)).isEqualTo(new Accepted(BigDecimal.ZERO));
        assertThat(invalid.evaluate(document, "selected", SOURCES, COMPILED)).isEqualTo(new Unavailable(Reason.TECHNICAL_FAILURE));
    }

    @Test
    void rejectsForeignLogicalItemsAndLlmScoreOwnershipBeforeAnyWork() {
        var catalog = mock(CriteriaCatalog.class);
        var analyzers = mock(StaticAnalyzerRegistry.class);
        var evaluator = new GradingPlanDeterministicEvaluator(catalog, analyzers);
        var llm = new GradingPlanDocument.Item("design", GradingPlan.Source.NON_DETERMINISTIC,
                GradingPlanDocument.ReferenceType.LLM_CRITERION, "design", BigDecimal.TEN, 1, null,
                new GradingPlanDocument.Configuration("Design", "Assess design.", Map.of()));
        assertThatThrownBy(() -> evaluator.evaluate(document(List.of(llm)), "foreign", SOURCES, COMPILED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evaluator.evaluate(document(List.of(llm)), "design", SOURCES, COMPILED))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(catalog, analyzers);
    }

    private static CriterionCheck check(String id, Function<CheckInput, CriterionOutcome> operation) {
        return new CriterionCheck() {
            @Override public CriterionDescriptor descriptor() {
                return new CriterionDescriptor(id, id, "Test criterion.", Category.PROJECT, Importance.MEDIUM, List.of(),
                        List.of(new LanguageSupport(ProgrammingLanguage.JAVA, Applicability.APPLICABLE, null)));
            }
            @Override public CriterionOutcome evaluate(CheckInput input) { return operation.apply(input); }
        };
    }

    private static CriterionOutcome done(String score) {
        return CriterionOutcome.completed(new BigDecimal(score), Applicability.APPLICABLE, List.of(), List.of(), Map.of(), "test", "1");
    }

    private static GradingPlanDocument.Item item(String id, GradingPlanDocument.ReferenceType type, String ref, Map<String, Object> params) {
        return new GradingPlanDocument.Item(id, GradingPlan.Source.DETERMINISTIC, type, ref, BigDecimal.TEN, 1, null,
                new GradingPlanDocument.Configuration(id, "Test expectation.", params));
    }

    private static GradingPlanDocument document(List<GradingPlanDocument.Item> items) {
        return new GradingPlanDocument(1, ProgrammingLanguage.JAVA, BigDecimal.valueOf(70), items, List.of());
    }
}
