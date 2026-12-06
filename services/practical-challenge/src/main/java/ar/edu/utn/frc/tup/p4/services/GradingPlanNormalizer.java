package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricCodec;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Compiles authored criteria against existing adapters without selecting a legacy rubric. */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class GradingPlanNormalizer {
    /** Version of the deterministic adapter policy captured with every immutable plan. */
    public static final String POLICY_VERSION = "grading-plan-adapters-v1";
    /** Closed parameter key of the existing style adapter. */
    private static final String STYLE_CHECKS = "style_checks";
    /** Existing criteria and typed parameter defaults. */
    private final CriteriaCatalog catalog;
    /** Existing document validation; temporary single-item profiles are never persisted. */
    private final RubricValidator rubrics;
    /** Existing codec for the validator's closed tree. */
    private final RubricCodec codec;
    /** Deployment support, not a new language registry. */
    private final ToolchainRegistry toolchains;
    /** Actual deterministic dimension applicability. */
    private final StaticAnalyzerRegistry analyzers;
    /** Refactoring analyzer applicability; absent in unit-built instances. */
    private RefactoringStaticAnalysis refactoringAnalysis;
    /** Validation also applies to internal callers, not only HTTP. */
    private final Validator validation;

    /**
     * Wires the refactoring analyzer used by refactoring plans.
     * @param analysis the refactoring static-analysis capability
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringAnalysis = analysis;
    }

    /**
     * Normalizes defaults before hashing/storage; retries never consult new defaults.
     * @param document complete authoring document
     * @return normalized immutable content
     */
    public GradingPlanDocument normalize(GradingPlanDocument document) {
        return normalize(document, false);
    }

    /**
     * Normalizes defaults with the rubric context of the challenge.
     * @param document complete authoring document
     * @param refactoring whether the challenge is a refactoring one
     * @return normalized immutable content
     */
    public GradingPlanDocument normalize(GradingPlanDocument document, boolean refactoring) {
        if (document == null || !validation.validate(document).isEmpty() || !toolchains.isEnabled(document.language())) {
            throw invalid();
        }
        try {
            document.policy();
            Set<String> references = new HashSet<>();
            var items = document.items().stream()
                    .map(item -> normalizeItem(document, item, references, refactoring)).toList();
            var sections = document.instructionSections().stream().map(section ->
                    new GradingRubric.InstructionSection(section.sectionId(), section.title(), section.content())).toList();
            new GradingRubric(List.of(new GradingRubric.Criterion("validation", "Validation", "Validation",
                    BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE))),
                    sections);
            return new GradingPlanDocument(1, document.language(), document.passingThreshold().setScale(2), items,
                    List.copyOf(document.instructionSections()),
                    GradingPromptRenderer.storedEditableInstructions(document.promptInstructions()),
                    // A plan written now keeps the current applicability of the catalog.
                    ApplicabilityRevision.CURRENT);
        } catch (IllegalArgumentException invalidContent) {
            var rejection = invalid();
            rejection.initCause(invalidContent);
            throw rejection;
        }
    }

    private GradingPlanDocument.Item normalizeItem(GradingPlanDocument document, GradingPlanDocument.Item item,
                                                  Set<String> references, boolean refactoring) {
        if (!references.add(item.source() + ":" + item.refType() + ":" + item.refId())) {
            throw invalid();
        }
        GradingPlanDocument.Configuration configuration;
        if (item.source() == GradingPlan.Source.NON_DETERMINISTIC) {
            configuration = llm(item);
        } else if (item.refType() == GradingPlanDocument.ReferenceType.CATALOG_CRITERION) {
            configuration = criterion(document, item);
        } else if (item.refType() == GradingPlanDocument.ReferenceType.DIMENSION) {
            configuration = dimension(document, item, refactoring);
        } else {
            throw invalid();
        }
        return new GradingPlanDocument.Item(item.itemId(), item.source(), item.refType(), item.refId(),
                item.weight().setScale(2), item.priority(), item.minimum() == null ? null : item.minimum().setScale(2), configuration);
    }

    private GradingPlanDocument.Configuration llm(GradingPlanDocument.Item item) {
        if (item.refType() != GradingPlanDocument.ReferenceType.LLM_CRITERION || !item.itemId().equals(item.refId())
                || item.configuration().params() != null && !item.configuration().params().isEmpty()) {
            throw invalid();
        }
        var criterion = new GradingRubric.Criterion(item.itemId(), item.configuration().label(),
                item.configuration().description(), BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE));
        return new GradingPlanDocument.Configuration(criterion.label(), criterion.description(), Map.of());
    }

    private GradingPlanDocument.Configuration criterion(GradingPlanDocument document, GradingPlanDocument.Item item) {
        var check = catalog.find(item.refId()).orElseThrow(GradingPlanNormalizer::invalid);
        var input = new RubricDocument(1, document.language(), new RubricDocument.Base(null, null,
                new RubricDocument.Weights(0, 0, 0, 0), 0, List.of()),
                new RubricDocument.Criteria(GradingPlanLimits.MAX_SCORE, PendingPolicy.HOLD,
                        List.of(new RubricDocument.Item(item.refId(), true, null,
                                BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE), item.configuration().params()))));
        var outcome = rubrics.validate(codec.toTree(input));
        if (!outcome.valid()) {
            throw invalid();
        }
        var params = outcome.rubric().document().criteria().items().getFirst().params();
        return new GradingPlanDocument.Configuration(check.descriptor().name(), check.descriptor().description(),
                Collections.unmodifiableMap(new TreeMap<>(params)));
    }

    private GradingPlanDocument.Configuration dimension(GradingPlanDocument document, GradingPlanDocument.Item item,
            boolean refactoring) {
        String dimension = item.refId().toLowerCase(Locale.ROOT);
        List<String> applicable = refactoring && refactoringAnalysis != null
                ? refactoringAnalysis.applicableDimensionsOf(document.language())
                : analyzers.applicableDimensionsOf(document.language());
        if (!Set.of("CORRECTNESS", "COMPLEXITY", "STYLE").contains(item.refId())
                || !applicable.contains(dimension)) {
            throw invalid();
        }
        Map<String, Object> params = item.configuration().params() == null ? Map.of() : item.configuration().params();
        if (!"STYLE".equals(item.refId())) {
            if (!params.isEmpty()) {
                throw invalid();
            }
            return new GradingPlanDocument.Configuration(item.refId(), "Existing " + dimension + " measurement.", Map.of());
        }
        if (params.keySet().stream().anyMatch(key -> !STYLE_CHECKS.equals(key))) {
            throw invalid();
        }
        List<String> checks = params.containsKey(STYLE_CHECKS)
                ? explicitStyleChecks(document.language(), params.get(STYLE_CHECKS), refactoring)
                : defaultStyleChecks(document.language(), refactoring);
        if (checks.isEmpty()) {
            throw invalid();
        }
        return new GradingPlanDocument.Configuration("STYLE", "Existing configured style checks.", Map.of(STYLE_CHECKS, checks));
    }

    private List<String> explicitStyleChecks(ProgrammingLanguage language, Object value, boolean refactoring) {
        if (!(value instanceof List<?> given) || given.isEmpty() || given.stream().anyMatch(item -> !(item instanceof String))) {
            throw invalid();
        }
        var checks = given.stream().map(String.class::cast).distinct().sorted().toList();
        var supported = styleChecksOf(language, refactoring).stream().map(Enum::name).toList();
        if (!supported.containsAll(checks)) {
            throw invalid();
        }
        return checks;
    }

    private List<String> defaultStyleChecks(ProgrammingLanguage language, boolean refactoring) {
        return (refactoring && refactoringAnalysis != null
                ? refactoringAnalysis.defaultStyleChecksOf(language)
                : analyzers.defaultStyleChecksOf(language))
                .stream().map(StyleCheck::name).sorted().toList();
    }

    private Set<StyleCheck> styleChecksOf(ProgrammingLanguage language, boolean refactoring) {
        return refactoring && refactoringAnalysis != null
                ? refactoringAnalysis.styleChecksOf(language)
                : analyzers.styleChecksOf(language);
    }

    private static InvalidEvaluationRubricException invalid() {
        return new InvalidEvaluationRubricException("The grading plan has invalid weights, references, parameters or language support");
    }
}
