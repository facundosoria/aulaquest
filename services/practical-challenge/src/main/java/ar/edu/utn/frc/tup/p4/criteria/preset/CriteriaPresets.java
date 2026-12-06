package ar.edu.utn.frc.tup.p4.criteria.preset;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.ApplicabilityRevision;
import ar.edu.utn.frc.tup.p4.criteria.model.ComponentScope;
import ar.edu.utn.frc.tup.p4.criteria.spec.ComponentResolver;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricValidator;
import ar.edu.utn.frc.tup.p4.criteria.spec.ValidationOutcome;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Ready-made rubrics for three levels of a course, so an author starts from a sensible
 * configuration instead of an empty page. A preset lists criteria by id with thresholds already
 * set; for each language it keeps only the criteria that apply and is validated like any rubric,
 * so what the client receives is always a valid, normalized document.
 *
 * <p>Why these levels: an introductory course needs the habits that cost nothing to teach (clear
 * names, no leftovers, a README) and tolerates long functions; an intermediate course asks for small
 * functions, no duplicated code and good error handling; an advanced course also asks for design
 * (single responsibility, inheritance) and tests, with stricter thresholds. In every preset
 * correctness keeps at least half of the grade and the base dimensions that a language cannot
 * produce are left at zero, so the same preset is valid in every language.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings({
    "PMD.AvoidDuplicateLiterals",
    "PMD.AvoidInstantiatingObjectsInLoops",
    "PMD.CommentSize",
    "PMD.ReturnEmptyCollectionRatherThanNull"})
public class CriteriaPresets {

    /** Minimum correctness shared by the three levels: below it, quality does not grant the other dimensions. */
    private static final int CORRECTNESS_THRESHOLD = 50;

    /**
     * The three levels, from the lightest to the strictest.
     */
    private static final List<Level> LEVELS = List.of(
            new Level("introductory", "Introductorio",
                    "Hábitos básicos: nombres claros, nada de código sobrante ni de depuración, y un README.",
                    70, 30, List.of(
                            entry("clear_naming", "HIGH", Map.of()),
                            entry("no_dead_code", "MEDIUM", Map.of()),
                            entry("no_debug_code", "MEDIUM", Map.of()),
                            entry("error_handling", "MEDIUM", Map.of("forbid_catch_generic", false,
                                    "forbid_generic_throws", false)),
                            entry("project_structure", "LOW", Map.of("required_files", List.of("README.md"),
                                    "forbidden_files", List.of("target/", "node_modules/", "*.class"))))),
            new Level("intermediate", "Intermedio",
                    "Funciones cortas, sin duplicación y con buen manejo de errores.",
                    60, 40, List.of(
                            entry("short_functions", "HIGH", Map.of("max_statements", 30, "max_nesting", 4,
                                    "max_params", 5, "max_complexity", 12)),
                            entry("clear_naming", "MEDIUM", Map.of()),
                            entry("no_dead_code", "MEDIUM", Map.of()),
                            entry("no_debug_code", "MEDIUM", Map.of()),
                            entry("error_handling", "MEDIUM", Map.of()),
                            entry("no_duplicated_code", "MEDIUM", Map.of("min_tokens", 100,
                                    "max_duplicated_percent", 10)),
                            entry("single_responsibility", "LOW", Map.of()),
                            entry("project_structure", "LOW", Map.of("required_files", List.of("README.md"),
                                    "forbidden_files", List.of("target/", "node_modules/", "*.class"))))),
            new Level("advanced", "Avanzado",
                    "Diseño y pruebas: responsabilidad única, herencia, tests propios y umbrales estrictos.",
                    50, 50, List.of(
                            entry("short_functions", "HIGH", Map.of("max_statements", 20, "max_nesting", 3,
                                    "max_params", 4, "max_complexity", 8)),
                            entry("single_responsibility", "HIGH", Map.of("max_methods", 12, "max_fields", 8,
                                    "max_file_lines", 250)),
                            entry("clear_naming", "MEDIUM", Map.of()),
                            entry("no_dead_code", "MEDIUM", Map.of()),
                            entry("error_handling", "HIGH", Map.of()),
                            entry("no_debug_code", "MEDIUM", Map.of()),
                            entry("no_duplicated_code", "HIGH", Map.of("min_tokens", 75,
                                    "max_duplicated_percent", 5)),
                            entry("inheritance_polymorphism", "MEDIUM", Map.of()),
                            entry("student_tests", "MEDIUM", Map.of("min_tests", 3)),
                            entry("project_structure", "LOW", Map.of("required_files", List.of("README.md"),
                                    "forbidden_files", List.of("target/", "node_modules/", "*.class"))))));

    /** Web framework of a Spring Boot stack. */
    public static final String SPRING_BOOT = "spring_boot";

    /** Web framework of an ASP.NET Core stack. */
    public static final String ASPNET_CORE = "aspnet_core";

    /** Function limits of a backend in the stack presets. */
    private static final Map<String, Object> FUNCTION_LIMITS = Map.of("max_statements", 30, "max_nesting", 4,
            "max_params", 5, "max_complexity", 12);

    /** Duplication tolerated by the stack presets. */
    private static final Map<String, Object> DUPLICATION = Map.of("min_tokens", 100, "max_duplicated_percent", 10);

    /** Own tests the Spring and ASP.NET presets ask for. */
    private static final Map<String, Object> OWN_TESTS = Map.of("min_tests", 3);

    /** Endpoints the professor completes: the preset brings the criterion empty. */
    private static final Map<String, Object> NO_ENDPOINTS = Map.of("endpoints", List.of());

    /** Files any API asks for: the README, and none from compilation or dependencies. */
    private static final Map<String, Object> README = Map.of("required_files", List.of("README.md"),
            "forbidden_files", List.of("target/", "bin/", "obj/", "node_modules/"));

    /**
     * The presets that fit a stack or a composition. Their ids are new: the three levels above do not change.
     */
    private static final List<StackLevel> STACKS = List.of(
            new StackLevel("api-basic", "API básica",
                    "Backend con servidor propio: los endpoints que pide la consigna, nombres claros, errores bien "
                            + "manejados y funciones cortas.",
                    60, 40, shape -> backendLanguage(shape.language()), shape -> apiEntries(false)),
            new StackLevel("spring-web", "Spring Boot",
                    "API con Spring Boot: lo de la API básica más responsabilidad única, sin duplicación y tests "
                            + "propios.",
                    55, 45, shape -> shape.language() == ProgrammingLanguage.JAVA
                            && SPRING_BOOT.equals(shape.framework()), shape -> apiEntries(true)),
            new StackLevel("aspnet-web", "ASP.NET Core",
                    "API con ASP.NET Core: lo de la API básica más responsabilidad única, sin duplicación y tests "
                            + "propios.",
                    55, 45, shape -> shape.language() == ProgrammingLanguage.CSHARP
                            && ASPNET_CORE.equals(shape.framework()), shape -> apiEntries(true)),
            new StackLevel("fullstack", "Backend y frontend",
                    "Cada parte se mide con su lenguaje: los endpoints y el manejo de errores del backend, y las "
                            + "funciones cortas y la limpieza del frontend.",
                    50, 50, CriteriaPresets::isFullstack, CriteriaPresets::fullstackEntries));

    /**
     * The closed catalog, to keep only the criteria that exist.
     */
    private final CriteriaCatalog catalog;

    /**
     * Validator every preset goes through.
     */
    private final RubricValidator validator;

    /**
     * A preset ready to be offered.
     *
     * @param id stable id
     * @param name name shown to a person
     * @param description what the level asks for
     * @param rubric the validated rubric for the language
     */
    public record Preset(String id, String name, String description, NormalizedRubric rubric) {
    }

    /**
     * The presets for a language.
     * @param language the language of the rubric
     * @return the presets that have at least one criterion for it, from the lightest to the strictest
     */
    public List<Preset> forLanguage(ProgrammingLanguage language) {
        List<Preset> presets = new ArrayList<>();
        for (Level level : LEVELS) {
            Map<String, Object> tree = tree(level, language);
            if (tree != null) {
                ValidationOutcome outcome = validator.validate(tree);
                if (outcome.valid()) {
                    presets.add(new Preset(level.id(), level.name(), level.description(), outcome.rubric()));
                } else {
                    log.warn("The preset {} is not valid for {}: {}", level.id(), language, outcome.errors());
                }
            }
        }
        return presets;
    }

    /**
     * The presets of a challenge: the three levels of its language plus the ones that fit its stack or its
     * composition. The levels are exactly what {@link #forLanguage} returns.
     * @param shape the language, web framework and components of the challenge
     * @return the presets that apply, from the lightest level to the most specific stack
     */
    public List<Preset> forChallenge(ChallengeShape shape) {
        List<Preset> presets = new ArrayList<>(forLanguage(shape.language()));
        ComponentResolver resolver = resolverOf(shape);
        for (StackLevel stack : STACKS) {
            if (stack.fits().test(shape)) {
                Map<String, Object> tree = tree(stack.correctness(), stack.blockWeight(), stack.entries().apply(shape),
                        shape.language(), false);
                if (tree != null) {
                    ValidationOutcome outcome = validator.validate(tree, false, resolver);
                    if (outcome.valid()) {
                        presets.add(new Preset(stack.id(), stack.name(), stack.description(), outcome.rubric()));
                    } else {
                        log.warn("The preset {} is not valid for {}: {}", stack.id(), shape.language(),
                                outcome.errors());
                    }
                }
            }
        }
        return presets;
    }

    /**
     * The ids of every preset.
     * @return the ids, in order
     */
    public List<String> ids() {
        return LEVELS.stream().map(Level::id).toList();
    }

    /**
     * The ids of the presets that depend on the stack or the composition of a challenge.
     * @return the ids, in order
     */
    public List<String> stackIds() {
        return STACKS.stream().map(StackLevel::id).toList();
    }

    /**
     * What the presets need to know about a challenge to choose the ones that fit.
     *
     * @param language language of the rubric
     * @param framework web framework of its stack ({@code spring_boot} or {@code aspnet_core}), or null
     * @param components the components of its composition, empty when it has none
     */
    public record ChallengeShape(ProgrammingLanguage language, String framework, List<ComponentScope> components) {
    }

    private static ComponentResolver resolverOf(ChallengeShape shape) {
        return new ComponentResolver() {
            @Override
            public Optional<ComponentScope> resolve(String componentId) {
                return shape.components().stream().filter(scope -> scope.id().equals(componentId)).findFirst();
            }

            @Override
            public List<String> ids() {
                return shape.components().stream().map(ComponentScope::id).toList();
            }
        };
    }

    private Map<String, Object> tree(Level level, ProgrammingLanguage language) {
        return tree(level.correctness(), level.blockWeight(), level.entries(), language, true);
    }

    private Map<String, Object> tree(int correctness, int blockWeight, List<Entry> entries,
            ProgrammingLanguage language, boolean original) {
        List<Object> items = new ArrayList<>();
        for (Entry entry : entries) {
            // The original levels keep what they had: only the criteria that already applied to the language.
            ProgrammingLanguage measured = entry.component() == null ? language : entry.componentLanguage();
            boolean applies = catalog.find(entry.criterionId())
                    .map(check -> (original ? check.descriptor().supportFor(measured, ApplicabilityRevision.LEGACY)
                            : check.descriptor().supportFor(measured, ApplicabilityRevision.CURRENT))
                            .applicability() != Applicability.NOT_APPLICABLE)
                    .orElse(false);
            if (applies) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("criterion_id", entry.criterionId());
                item.put("importance", entry.importance());
                if (entry.component() != null) {
                    item.put("component", entry.component());
                }
                item.put("params", entry.params());
                items.add(item);
            }
        }
        if (items.isEmpty()) {
            return null;
        }
        Map<String, Object> weights = new LinkedHashMap<>();
        weights.put("correctness", correctness);
        weights.put("performance", 0);
        weights.put("complexity", 0);
        weights.put("style", 0);
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("weights", weights);
        base.put("correctness_threshold", CORRECTNESS_THRESHOLD);
        base.put("style_checks", List.of());
        Map<String, Object> criteria = new LinkedHashMap<>();
        criteria.put("block_weight", blockWeight);
        criteria.put("items", items);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema_version", RubricDocument.SCHEMA_VERSION);
        root.put("language", language.name());
        root.put("base", base);
        root.put("criteria", criteria);
        return root;
    }

    private static boolean backendLanguage(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.JAVA || language == ProgrammingLanguage.CSHARP;
    }

    private static boolean isBackend(ComponentScope scope) {
        return "BACKEND".equals(scope.function()) && backendLanguage(scope.language());
    }

    private static boolean isFrontend(ComponentScope scope) {
        return "FRONTEND".equals(scope.function()) && (scope.language() == ProgrammingLanguage.TYPESCRIPT
                || scope.language() == ProgrammingLanguage.JAVASCRIPT);
    }

    private static boolean isFullstack(ChallengeShape shape) {
        return shape.components().stream().anyMatch(CriteriaPresets::isBackend)
                && shape.components().stream().anyMatch(CriteriaPresets::isFrontend);
    }

    private static List<Entry> apiEntries(boolean design) {
        List<Entry> entries = new ArrayList<>(List.of(
                entry("required_endpoints", "HIGH", NO_ENDPOINTS),
                entry("short_functions", "HIGH", FUNCTION_LIMITS),
                entry("clear_naming", "MEDIUM", Map.of()),
                entry("error_handling", "HIGH", Map.of()),
                entry("no_debug_code", "MEDIUM", Map.of()),
                entry("no_dead_code", "MEDIUM", Map.of()),
                entry("no_duplicated_code", "MEDIUM", DUPLICATION)));
        if (design) {
            entries.add(entry("single_responsibility", "MEDIUM", Map.of()));
            entries.add(entry("student_tests", "MEDIUM", OWN_TESTS));
        }
        entries.add(entry("project_structure", "LOW", README));
        return entries;
    }

    private static List<Entry> fullstackEntries(ChallengeShape shape) {
        List<Entry> entries = new ArrayList<>();
        for (ComponentScope backend : shape.components().stream().filter(CriteriaPresets::isBackend).toList()) {
            entries.add(entry("required_endpoints", "HIGH", NO_ENDPOINTS, backend));
            entries.add(entry("short_functions", "HIGH", FUNCTION_LIMITS, backend));
            entries.add(entry("clear_naming", "MEDIUM", Map.of(), backend));
            entries.add(entry("error_handling", "MEDIUM", Map.of(), backend));
            entries.add(entry("no_dead_code", "MEDIUM", Map.of(), backend));
        }
        for (ComponentScope frontend : shape.components().stream().filter(CriteriaPresets::isFrontend).toList()) {
            entries.add(entry("short_functions", "MEDIUM", FUNCTION_LIMITS, frontend));
            entries.add(entry("clear_naming", "MEDIUM", Map.of(), frontend));
            entries.add(entry("no_debug_code", "MEDIUM", Map.of(), frontend));
            entries.add(entry("no_dead_code", "MEDIUM", Map.of(), frontend));
        }
        entries.add(entry("project_structure", "LOW", README));
        return entries;
    }

    private static Entry entry(String criterionId, String importance, Map<String, Object> params) {
        return new Entry(criterionId, importance, params, null, null);
    }

    private static Entry entry(String criterionId, String importance, Map<String, Object> params,
            ComponentScope scope) {
        return new Entry(criterionId, importance, params, scope.id(), scope.language());
    }

    // One level of the course.
    private record Level(String id, String name, String description, int correctness, int blockWeight,
            List<Entry> entries) {
    }

    // One criterion of a level.
    private record Entry(String criterionId, String importance, Map<String, Object> params, String component,
            ProgrammingLanguage componentLanguage) {
    }

    // A preset that depends on the stack or the composition of the challenge.
    private record StackLevel(String id, String name, String description, int correctness, int blockWeight,
            Predicate<ChallengeShape> fits, Function<ChallengeShape, List<Entry>> entries) {
    }
}
