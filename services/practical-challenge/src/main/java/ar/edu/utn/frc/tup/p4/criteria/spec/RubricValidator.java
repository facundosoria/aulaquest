package ar.edu.utn.frc.tup.p4.criteria.spec;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.LanguageSupport;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Validates a rubric document against the closed catalog and the language, and normalizes it:
 * defaults are filled in and the effective weights are computed. It never saves anything.
 */
@Component
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize", "PMD.GodClass"})
public final class RubricValidator {

    /** Total every weight group must reach. */
    private static final int HUNDRED = 100;

    /** Keys of the base dimensions, in display order. */
    private static final List<String> BASE_KEYS = List.of("correctness", "performance", "complexity", "style");

    /** Path of the base weights. */
    private static final String WEIGHTS_PATH = "base.weights";

    /** Path of the criteria block weight. */
    private static final String BLOCK_PATH = "criteria.block_weight";

    /** The closed catalog of criteria. */
    private final CriteriaCatalog catalog;

    /** Static analyzers, which decide the dimensions a language can produce. */
    private final StaticAnalyzerRegistry analyzers;

    /** Languages the deployment serves. */
    private final ToolchainRegistry toolchains;

    /** Refactoring analyzers; absent in unit-built instances. */
    private RefactoringStaticAnalysis refactoringAnalyzers;

    /** Reader of the generic tree. */
    private final RubricReader reader = new RubricReader();

    /** Validator of the parameters. */
    private final ParamValidator paramValidator = new ParamValidator();

    /** Calculator of the effective weights. */
    private final WeightCalculator calculator = new WeightCalculator();

    /**
     * Creates the validator.
     * @param criteriaCatalog the closed catalog
     * @param staticAnalyzers the static analyzers
     * @param toolchainRegistry the served languages
     */
    public RubricValidator(CriteriaCatalog criteriaCatalog, StaticAnalyzerRegistry staticAnalyzers,
            ToolchainRegistry toolchainRegistry) {
        this.catalog = criteriaCatalog;
        this.analyzers = staticAnalyzers;
        this.toolchains = toolchainRegistry;
    }

    /**
     * Wires the refactoring analyzers used by a refactoring rubric.
     * @param analysis the refactoring static-analysis capability
     */
    @Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringAnalyzers = analysis;
    }

    /**
     * Reads and validates a parsed JSON or YAML document.
     * @param tree the parsed document
     * @return the outcome, with the normalized rubric when it is valid
     */
    public ValidationOutcome validate(Object tree) {
        return validate(tree, false);
    }

    /**
     * Reads and validates a parsed JSON or YAML document.
     * @param tree the parsed document
     * @param refactoring whether the document configures a refactoring challenge
     * @return the outcome, with the normalized rubric when it is valid
     */
    public ValidationOutcome validate(Object tree, boolean refactoring) {
        return validate(tree, refactoring, null);
    }

    /**
     * Reads and validates a parsed JSON or YAML document of a challenge that has a composition.
     * @param tree the parsed document
     * @param refactoring whether the document configures a refactoring challenge
     * @param components the components of the challenge; the criteria that name a component are resolved against
     *        them. Null keeps the components a stored document already carries, as when it is read back.
     * @return the outcome, with the normalized rubric when it is valid
     */
    public ValidationOutcome validate(Object tree, boolean refactoring, ComponentResolver components) {
        Issues issues = new Issues();
        RubricDocument document = reader.read(tree, issues);
        NormalizedRubric rubric = null;
        if (document != null && !issues.hasErrors()) {
            rubric = check(document, issues, refactoring, components);
        }
        return new ValidationOutcome(issues.hasErrors() ? null : rubric, issues.errors(), issues.warnings());
    }

    private NormalizedRubric check(RubricDocument document, Issues issues, boolean refactoring,
            ComponentResolver components) {
        if (document.schemaVersion() == null) {
            issues.error("schema_version", IssueCode.REQUIRED, "Falta schema_version");
        } else if (document.schemaVersion() != RubricDocument.SCHEMA_VERSION) {
            issues.error("schema_version", IssueCode.UNKNOWN_VALUE, "Sólo existe la versión 1 del esquema",
                    Map.of("available", List.of(RubricDocument.SCHEMA_VERSION)));
        }
        ProgrammingLanguage language = servedLanguage(document.language(), issues);
        if (document.base() == null || document.base().weights() == null) {
            issues.error(WEIGHTS_PATH, IssueCode.REQUIRED, "Faltan los pesos de las dimensiones base");
        }
        if (language == null || issues.hasErrors()) {
            return null;
        }
        RubricDocument.Weights weights = document.base().weights();
        RubricDocument.Criteria criteria = document.criteria();
        int blockWeight = criteria == null || criteria.blockWeight() == null ? 0 : criteria.blockWeight();
        requireWeights(weights, issues);
        if (criteria != null && criteria.blockWeight() == null) {
            issues.error(BLOCK_PATH, IssueCode.REQUIRED, "Falta block_weight");
        }
        if (issues.hasErrors()) {
            return null;
        }
        List<String> applicable = applicableDimensionsOf(language, refactoring);
        checkDimensions(weights, applicable, issues);
        checkTotal(weights, blockWeight, issues);
        List<String> styleChecks = styleChecks(document.base(), weights, language, refactoring, issues);
        int revision = revisionOf(criteria);
        List<RubricDocument.Item> items = items(criteria, language, revision, components, issues);
        boolean blockApplicable = blockApplicable(items, language, revision);
        checkBlock(blockWeight, items, language, blockApplicable, issues);
        if (issues.hasErrors()) {
            return null;
        }
        return normalized(document, language, styleChecks, items, applicable, blockApplicable);
    }

    // Revision of the applicability a block is validated with: the one it already carries, or the current one for
    // a block that has none, because a rubric that is being written now gets the catalog of today.
    private static int revisionOf(RubricDocument.Criteria criteria) {
        return criteria == null || criteria.applicabilityRevision() == null ? ApplicabilityRevision.CURRENT
                : criteria.applicabilityRevision();
    }

    private ProgrammingLanguage servedLanguage(ProgrammingLanguage language, Issues issues) {
        if (language == null) {
            issues.error("language", IssueCode.REQUIRED, "Falta el lenguaje");
            return null;
        }
        if (!toolchains.isEnabled(language)) {
            issues.error("language", IssueCode.LANGUAGE_UNSUPPORTED,
                    "El lenguaje " + language + " no está habilitado en este despliegue",
                    Map.of("available", toolchains.enabledLanguages().stream().map(Enum::name).toList()));
            return null;
        }
        return language;
    }

    private void requireWeights(RubricDocument.Weights weights, Issues issues) {
        Map<String, Integer> given = baseWeights(weights);
        given.forEach((key, value) -> {
            if (value == null) {
                issues.error(WEIGHTS_PATH + "." + key, IssueCode.REQUIRED, "Falta el peso de " + key);
            }
        });
    }

    private Map<String, Integer> baseWeights(RubricDocument.Weights weights) {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put("correctness", weights.correctness());
        map.put("performance", weights.performance());
        map.put("complexity", weights.complexity());
        map.put("style", weights.style());
        return map;
    }

    private List<String> applicableDimensionsOf(ProgrammingLanguage language, boolean refactoring) {
        return refactoring && refactoringAnalyzers != null
                ? refactoringAnalyzers.applicableDimensionsOf(language)
                : analyzers.applicableDimensionsOf(language);
    }

    private Set<StyleCheck> styleChecksOf(ProgrammingLanguage language, boolean refactoring) {
        return refactoring && refactoringAnalyzers != null
                ? refactoringAnalyzers.styleChecksOf(language)
                : analyzers.styleChecksOf(language);
    }

    private Set<StyleCheck> defaultStyleChecksOf(ProgrammingLanguage language, boolean refactoring) {
        return refactoring && refactoringAnalyzers != null
                ? refactoringAnalyzers.defaultStyleChecksOf(language)
                : analyzers.defaultStyleChecksOf(language);
    }

    private void checkDimensions(RubricDocument.Weights weights, List<String> applicable, Issues issues) {
        baseWeights(weights).forEach((key, value) -> {
            if (value > 0 && !applicable.contains(key)) {
                issues.error(WEIGHTS_PATH + "." + key, IssueCode.DIMENSION_NOT_APPLICABLE,
                        "La dimensión " + key + " no se puede calcular para este lenguaje; ponele peso 0",
                        Map.of("available", applicable));
            }
        });
    }

    private void checkTotal(RubricDocument.Weights weights, int blockWeight, Issues issues) {
        int baseTotal = baseWeights(weights).values().stream().mapToInt(Integer::intValue).sum();
        if (baseTotal + blockWeight != HUNDRED) {
            issues.error(WEIGHTS_PATH, IssueCode.WEIGHTS_TOTAL,
                    "Los pesos de la base (" + baseTotal + ") más block_weight (" + blockWeight
                            + ") deben sumar 100",
                    Map.of("expected", HUNDRED, "actual", baseTotal + blockWeight, "baseTotal", baseTotal,
                            "blockWeight", blockWeight));
        }
    }

    private List<String> styleChecks(RubricDocument.Base base, RubricDocument.Weights weights,
            ProgrammingLanguage language, boolean refactoring, Issues issues) {
        Set<StyleCheck> catalogOfLanguage = styleChecksOf(language, refactoring);
        Set<StyleCheck> chosen = EnumSet.noneOf(StyleCheck.class);
        if (base.styleChecks() == null) {
            chosen.addAll(defaultStyleChecksOf(language, refactoring));
        } else {
            for (int index = 0; index < base.styleChecks().size(); index++) {
                String id = base.styleChecks().get(index);
                addStyleCheck(id, "base.style_checks[" + index + "]", catalogOfLanguage, chosen, issues);
            }
        }
        if (chosen.isEmpty() && weights.style() > 0 && !issues.hasErrors()) {
            issues.error("base.style_checks", IssueCode.STYLE_WITHOUT_CHECKS,
                    "El peso de style es " + weights.style() + " pero no hay criterios de estilo elegidos",
                    Map.of("available", names(catalogOfLanguage)));
        }
        return names(chosen);
    }

    private void addStyleCheck(String id, String path, Set<StyleCheck> catalogOfLanguage, Set<StyleCheck> chosen,
            Issues issues) {
        Optional<StyleCheck> check = StyleCheck.find(id);
        if (check.isEmpty()) {
            issues.error(path, IssueCode.UNKNOWN_VALUE, "El criterio de estilo '" + id + "' no existe",
                    Map.of("available", names(StyleCheck.all())));
        } else if (!catalogOfLanguage.contains(check.get())) {
            issues.error(path, IssueCode.STYLE_CHECK_NOT_APPLICABLE,
                    "El criterio de estilo '" + id + "' no aplica a este lenguaje",
                    Map.of("available", names(catalogOfLanguage)));
        } else {
            chosen.add(check.get());
        }
    }

    private List<String> names(Set<StyleCheck> checks) {
        return Arrays.stream(StyleCheck.values()).filter(checks::contains).map(StyleCheck::name).toList();
    }

    private List<RubricDocument.Item> items(RubricDocument.Criteria criteria, ProgrammingLanguage language,
            int revision, ComponentResolver components, Issues issues) {
        if (criteria == null || criteria.items() == null) {
            return List.of();
        }
        List<RubricDocument.Item> normalized = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<RubricDocument.Item> raw = criteria.items();
        for (int index = 0; index < raw.size(); index++) {
            String path = "criteria.items[" + index + "]";
            RubricDocument.Item item = item(raw.get(index), path, language, revision, components, seen, issues);
            if (item != null) {
                normalized.add(item);
            }
        }
        checkExactWeights(normalized, issues);
        return normalized;
    }

    private RubricDocument.Item item(RubricDocument.Item submitted, String path, ProgrammingLanguage language,
            int revision, ComponentResolver components, Set<String> seen, Issues issues) {
        if (submitted.criterionId() == null) {
            issues.error(path + ".criterion_id", IssueCode.REQUIRED, "Falta criterion_id");
            return null;
        }
        Optional<CriterionCheck> check = catalog.find(submitted.criterionId());
        if (check.isEmpty()) {
            issues.error(path + ".criterion_id", IssueCode.UNKNOWN_CRITERION,
                    "El criterio '" + submitted.criterionId() + "' no existe en el catálogo",
                    Map.of("available", catalog.ids()));
            return null;
        }
        RubricDocument.Item scoped = resolveComponent(submitted, path, components, issues);
        if (scoped == null) {
            return null;
        }
        if (!seen.add(scoped.key())) {
            issues.error(path + ".criterion_id", IssueCode.DUPLICATE,
                    scoped.component() == null ? "El criterio '" + scoped.criterionId() + "' está repetido"
                            : "El criterio '" + scoped.criterionId() + "' está repetido para el componente '"
                            + scoped.component() + "'");
            return null;
        }
        RubricDocument.Item raw = scoped;
        if (raw.component() != null && check.get().descriptor().supportFor(raw.componentLanguage(), revision)
                .applicability() == Applicability.NOT_APPLICABLE) {
            issues.error(path + ".criterion_id", IssueCode.COMPONENT_CRITERION_NOT_APPLICABLE,
                    "El criterio '" + raw.criterionId() + "' no se puede medir en " + raw.componentLanguage()
                            + ", el lenguaje del componente '" + raw.component() + "'",
                    Map.of("component", raw.component(), "language", raw.componentLanguage().name(),
                            "reason", check.get().descriptor().supportFor(raw.componentLanguage(), revision)
                                    .reason()));
            return null;
        }
        CriterionDescriptor descriptor = check.get().descriptor();
        boolean enabled = raw.enabled() == null || raw.enabled();
        if (raw.importance() != null && raw.exactWeight() != null) {
            issues.error(path + ".exact_weight", IssueCode.WEIGHT_CONFLICT,
                    "Usá importance o exact_weight, no los dos");
            return null;
        }
        Map<String, Object> params = paramValidator.validate(descriptor, raw.params(), path + ".params", issues);
        check.get().paramProblems(params).forEach((id, problem) -> issues.error(path + ".params." + id,
                IssueCode.INVALID_PARAM, problem));
        warnSupport(descriptor, raw.languageIn(language), revision, enabled, path, issues);
        return new RubricDocument.Item(raw.criterionId(), enabled,
                raw.exactWeight() == null && raw.importance() == null ? descriptor.defaultImportance()
                        : raw.importance(), raw.exactWeight(), params, raw.component(), raw.componentRoot(),
                raw.componentLanguage());
    }

    // Resolves the component of an item against the composition of the challenge. An item without a component is
    // returned as is. When no resolver is given, the component a stored document already carries is kept.
    private RubricDocument.Item resolveComponent(RubricDocument.Item raw, String path, ComponentResolver components,
            Issues issues) {
        if (raw.component() == null) {
            return raw;
        }
        if (components == null) {
            if (raw.componentLanguage() == null) {
                issues.error(path + ".component", IssueCode.COMPONENT_UNAVAILABLE,
                        "No se puede resolver el componente '" + raw.component() + "' sin el desafío");
                return null;
            }
            return raw;
        }
        Optional<ComponentScope> scope = components.resolve(raw.component());
        if (scope.isEmpty()) {
            issues.error(path + ".component", components.ids().isEmpty() ? IssueCode.COMPONENT_UNAVAILABLE
                    : IssueCode.UNKNOWN_COMPONENT, components.ids().isEmpty()
                    ? "El desafío no tiene componentes: no se puede apuntar un criterio a '" + raw.component() + "'"
                    : "El componente '" + raw.component() + "' no existe en el desafío",
                    Map.of("available", components.ids()));
            return null;
        }
        return new RubricDocument.Item(raw.criterionId(), raw.enabled(), raw.importance(), raw.exactWeight(),
                raw.params(), raw.component(), scope.get().root(), scope.get().language());
    }

    private void warnSupport(CriterionDescriptor descriptor, ProgrammingLanguage language, int revision,
            boolean enabled, String path, Issues issues) {
        LanguageSupport support = descriptor.supportFor(language, revision);
        if (!enabled || support.applicability() == Applicability.APPLICABLE) {
            return;
        }
        boolean none = support.applicability() == Applicability.NOT_APPLICABLE;
        issues.warning(path + ".criterion_id", none ? IssueCode.CRITERION_NOT_APPLICABLE : IssueCode.CRITERION_PARTIAL,
                (none ? "No aplica a " + language + " y se deja afuera: " : "Cubre sólo una parte en " + language
                        + ": ") + support.reason(), Map.of("reason", support.reason()));
    }

    private void checkExactWeights(List<RubricDocument.Item> items, Issues issues) {
        List<RubricDocument.Item> enabled = items.stream().filter(RubricDocument.Item::enabled).toList();
        BigDecimal exactSum = enabled.stream().map(RubricDocument.Item::exactWeight)
                .filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean hasLevels = enabled.stream().anyMatch(item -> item.exactWeight() == null);
        boolean over = hasLevels ? exactSum.compareTo(BigDecimal.valueOf(HUNDRED)) >= 0
                : exactSum.compareTo(BigDecimal.valueOf(HUNDRED)) > 0;
        if (exactSum.signum() > 0 && over) {
            issues.error("criteria.items", IssueCode.WEIGHT_CONFLICT,
                    hasLevels ? "Los pesos exactos suman " + exactSum.toPlainString()
                            + " y no dejan nada para los criterios que usan importancia"
                            : "Los pesos exactos suman " + exactSum.toPlainString() + " y no pueden pasar de 100",
                    Map.of("actual", exactSum, "max", HUNDRED));
        }
    }

    private boolean blockApplicable(List<RubricDocument.Item> items, ProgrammingLanguage language, int revision) {
        return items.stream().anyMatch(item -> item.enabled() && catalog.find(item.criterionId()).orElseThrow()
                .descriptor().supportFor(item.languageIn(language), revision).applicability()
                != Applicability.NOT_APPLICABLE);
    }

    private void checkBlock(int blockWeight, List<RubricDocument.Item> items, ProgrammingLanguage language,
            boolean blockApplicable, Issues issues) {
        if (blockWeight > 0 && !blockApplicable && !issues.hasErrors()) {
            issues.error(BLOCK_PATH, IssueCode.NO_APPLICABLE_CRITERION,
                    "El bloque de criterios pesa " + blockWeight + " pero ningún criterio habilitado aplica a "
                            + language,
                    Map.of("available", catalog.descriptorsFor(language).stream().map(CriterionDescriptor::id)
                            .toList()));
        } else if (blockWeight == 0 && items.stream().anyMatch(RubricDocument.Item::enabled)) {
            issues.warning(BLOCK_PATH, IssueCode.INERT_CRITERIA,
                    "Hay criterios habilitados pero block_weight es 0, así que no cuentan", Map.of());
        }
    }

    private NormalizedRubric normalized(RubricDocument document, ProgrammingLanguage language,
            List<String> styleChecks, List<RubricDocument.Item> items, List<String> applicable,
            boolean blockApplicable) {
        RubricDocument.Criteria source = document.criteria();
        RubricDocument.Criteria criteria = source == null ? null : new RubricDocument.Criteria(source.blockWeight(),
                source.pendingPolicy() == null ? PendingPolicy.HOLD : source.pendingPolicy(), items,
                source.applicabilityRevision());
        RubricDocument.Base base = new RubricDocument.Base(document.base().presetName(),
                document.base().presetVersion(), document.base().weights(), document.base().correctnessThreshold(),
                styleChecks);
        RubricDocument normalized = new RubricDocument(RubricDocument.SCHEMA_VERSION, language, base, criteria);
        return new NormalizedRubric(normalized, effective(normalized, applicable, blockApplicable));
    }

    private NormalizedRubric.EffectiveWeights effective(RubricDocument document, List<String> applicable,
            boolean blockApplicable) {
        Map<String, Integer> raw = new LinkedHashMap<>(baseWeights(document.base().weights()));
        int blockWeight = document.criteria() == null ? 0 : document.criteria().blockWeight();
        raw.put(WeightCalculator.BLOCK_KEY, blockWeight);
        Map<String, BigDecimal> dimensions = calculator.dimensions(raw, applicable, blockApplicable);
        List<RubricDocument.Item> items = document.criteria() == null ? List.of() : document.criteria().items();
        int revision = revisionOf(document.criteria());
        List<WeightCalculator.Entry> entries = items.stream()
                .map(item -> entry(item, document.language(), revision)).toList();
        List<BigDecimal> inBlock = calculator.inBlock(entries);
        List<NormalizedRubric.ItemWeight> weights = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            weights.add(new NormalizedRubric.ItemWeight(items.get(index).key(), items.get(index).enabled(),
                    entries.get(index).applicability(), inBlock.get(index),
                    calculator.ofTotal(inBlock.get(index), dimensions.get(WeightCalculator.BLOCK_KEY))));
        }
        return new NormalizedRubric.EffectiveWeights(dimensions, weights);
    }

    private WeightCalculator.Entry entry(RubricDocument.Item item, ProgrammingLanguage language, int revision) {
        Applicability applicability = catalog.find(item.criterionId()).orElseThrow().descriptor()
                .supportFor(item.languageIn(language), revision).applicability();
        return new WeightCalculator.Entry(item.criterionId(), item.enabled(), applicability,
                item.importance() == null ? 0 : item.importance().level(), item.exactWeight());
    }
}
