package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.criteria.check.AdapterCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.ProjectStructureAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.TextCountAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.NoDuplicatedCodeAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.csharp.CSharpAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.csharp.CSharpCriteria;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.EndpointsAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.endpoints.Routes;
import ar.edu.utn.frc.tup.p4.criteria.check.java.ClearNamingJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.ErrorHandlingJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.InheritanceJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.NoDeadCodeJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.NoDebugCodeJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.ShortFunctionsJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.SingleResponsibilityJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.java.StudentTestsJavaAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.js.JsAdapter;
import ar.edu.utn.frc.tup.p4.criteria.check.sql.SqlCriteria;
import ar.edu.utn.frc.tup.p4.criteria.check.sql.SqlCriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.check.js.JsCriteria;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.tool.Globs;
import ar.edu.utn.frc.tup.p4.criteria.tool.SafeRegex;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CpdEngine;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdEngine;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Declares the criteria of the closed catalog. Adding a criterion means adding a bean here; adding
 * a language to a criterion means adding an adapter to its bean.
 */
@Configuration
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public class CriteriaConfiguration {

    /** Most globs a list parameter accepts. */
    private static final int MAX_GLOBS = 30;

    /**
     * Why TypeScript had no structure reader in the original catalog. A rubric saved before TypeScript was read
     * keeps this reason for the criteria that gained an adapter.
     */
    private static final String NO_TYPESCRIPT = "TypeScript todavía no tiene lector de estructura: sólo se miden "
            + "la duplicación, la estructura del proyecto y el conteo de texto";

    /** Criteria that gained a TypeScript adapter after the original catalog, with the reason they had before. */
    private static final Map<ProgrammingLanguage, String> TYPESCRIPT_ADDED =
            Map.of(ProgrammingLanguage.TYPESCRIPT, NO_TYPESCRIPT);

    /** No extra rule over the values of the parameters. */
    private static final java.util.function.Function<Map<String, Object>, Map<String, String>> NO_RULES =
            params -> Map.of();

    /** Why the endpoints are not read in the front languages. */
    private static final String NO_ENDPOINTS = "Los endpoints se leen del código de un backend Java o C#";

    /** Reader of TypeScript. */
    private static final JsProject.Dialect TS = JsProject.Dialect.TYPESCRIPT;

    /** What the C# single responsibility adapter cannot see. */
    private static final String CSHARP_NO_GOD_CLASS = "No se detectan clases Dios en C#: sólo se miden métodos, "
            + "atributos modificables y líneas por archivo";

    /** What the C# dead code adapter cannot see. */
    private static final String CSHARP_PARTIAL_DEAD_CODE = "Sólo campos privados, variables locales, métodos "
            + "privados y parámetros; los using no se revisan porque exigen resolver nombres";

    /** What the C# inheritance adapter cannot distinguish. */
    private static final String CSHARP_PARTIAL_INHERITANCE = "No se distingue de forma estática una clase base de "
            + "una interfaz: una base que el proyecto no declara como interfaz cuenta como clase heredada";

    /** Runs PMD for the Java criteria. */
    private final PmdEngine pmd;

    /** Runs CPD for the duplication criterion. */
    private final CpdEngine cpd;

    /**
     * Creates the configuration with the default limits of PMD.
     */
    public CriteriaConfiguration() {
        this(new PmdEngine(), new CpdEngine());
    }

    /**
     * Creates the configuration with a given PMD engine, to run with other limits.
     * @param engine the engine that runs PMD
     */
    public CriteriaConfiguration(PmdEngine engine) {
        this(engine, new CpdEngine());
    }

    /**
     * Creates the configuration with given engines, to run with other limits.
     * @param pmdEngine the engine that runs PMD
     * @param cpdEngine the engine that runs CPD
     */
    public CriteriaConfiguration(PmdEngine pmdEngine, CpdEngine cpdEngine) {
        this.pmd = pmdEngine;
        this.cpd = cpdEngine;
    }

    /**
     * The closed catalog of criteria, built from every criterion declared here.
     * @return the catalog
     */
    @Bean
    public CriteriaCatalog criteriaCatalog() {
        return new CriteriaCatalog(allChecks());
    }

    /**
     * Every criterion of the catalog. Adding a criterion means adding its factory to this list.
     * @return the criteria
     */
    public List<CriterionCheck> allChecks() {
        return List.of(shortFunctionsCriterion(), singleResponsibilityCriterion(), clearNamingCriterion(),
                noDeadCodeCriterion(), errorHandlingCriterion(), noDebugCodeCriterion(), noDuplicatedCodeCriterion(),
                inheritancePolymorphismCriterion(), studentTestsCriterion(), projectStructureCriterion(),
                textCountCriterion(), sqlNoSelectStarCriterion(), sqlExplicitJoinsCriterion(),
                sqlClearAliasesCriterion(), sqlRequiredClausesCriterion(), sqlForbiddenConstructsCriterion(),
                requiredEndpointsCriterion());
    }

    /**
     * Short and simple functions; Java is measured with PMD and JavaParser.
     * @return the criterion
     */
    public CriterionCheck shortFunctionsCriterion() {
        return new AdapterCheck(CriterionDescriptors.shortFunctions(),
                List.of(new ShortFunctionsJavaAdapter(pmd),
                new JsAdapter(Applicability.APPLICABLE, "", JsCriteria::shortFunctions),
                new JsAdapter(TS, Applicability.APPLICABLE, "", JsCriteria::shortFunctions),
                new CSharpAdapter(Applicability.APPLICABLE, "", CSharpCriteria::shortFunctions)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * Single responsibility; Java is measured with PMD.
     * @return the criterion
     */
    public CriterionCheck singleResponsibilityCriterion() {
        return new AdapterCheck(CriterionDescriptors.singleResponsibility(),
                List.of(new SingleResponsibilityJavaAdapter(pmd),
                new JsAdapter(Applicability.PARTIAL,
                        "En JavaScript no se detectan clases Dios y sólo se revisan las clases",
                        JsCriteria::singleResponsibility),
                new JsAdapter(TS, Applicability.PARTIAL,
                        "En TypeScript no se detectan clases Dios y sólo se revisan las clases",
                        JsCriteria::singleResponsibility),
                new CSharpAdapter(Applicability.PARTIAL, CSHARP_NO_GOD_CLASS,
                        CSharpCriteria::singleResponsibility)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * Clear names and conventions; Java is measured with PMD.
     * @return the criterion
     */
    public CriterionCheck clearNamingCriterion() {
        return new AdapterCheck(CriterionDescriptors.clearNaming(), List.of(new ClearNamingJavaAdapter(pmd),
                new JsAdapter(Applicability.APPLICABLE, "", JsCriteria::clearNaming),
                new JsAdapter(TS, Applicability.APPLICABLE, "", JsCriteria::clearNaming),
                new CSharpAdapter(Applicability.APPLICABLE, "", CSharpCriteria::clearNaming)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * No dead code; Java is measured with PMD.
     * @return the criterion
     */
    public CriterionCheck noDeadCodeCriterion() {
        return new AdapterCheck(CriterionDescriptors.noDeadCode(), List.of(new NoDeadCodeJavaAdapter(pmd),
                new JsAdapter(Applicability.PARTIAL,
                        "Sólo imports, variables y funciones de nivel superior sin uso", JsCriteria::noDeadCode),
                new JsAdapter(TS, Applicability.PARTIAL,
                        "Sólo imports, variables y funciones de nivel superior sin uso", JsCriteria::noDeadCode),
                new CSharpAdapter(Applicability.PARTIAL, CSHARP_PARTIAL_DEAD_CODE, CSharpCriteria::noDeadCode)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * Error handling; Java is measured with PMD.
     * @return the criterion
     */
    public CriterionCheck errorHandlingCriterion() {
        return new AdapterCheck(CriterionDescriptors.errorHandling(), List.of(new ErrorHandlingJavaAdapter(pmd),
                new JsAdapter(Applicability.PARTIAL,
                        "Sólo catch vacíos y throw de un texto", JsCriteria::errorHandling),
                new JsAdapter(TS, Applicability.PARTIAL,
                        "Sólo catch vacíos y throw de un texto", JsCriteria::errorHandling),
                new CSharpAdapter(Applicability.APPLICABLE, "", CSharpCriteria::errorHandling)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * No debugging code; Java is measured with PMD.
     * @return the criterion
     */
    public CriterionCheck noDebugCodeCriterion() {
        return new AdapterCheck(CriterionDescriptors.noDebugCode(), List.of(new NoDebugCodeJavaAdapter(pmd),
                new JsAdapter(Applicability.APPLICABLE, "", JsCriteria::noDebugCode),
                new JsAdapter(TS, Applicability.APPLICABLE, "", JsCriteria::noDebugCode),
                new CSharpAdapter(Applicability.APPLICABLE, "", CSharpCriteria::noDebugCode)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * No duplicated code; CPD reads Java, JavaScript and TypeScript, and C# brings its own tokenizer.
     * @return the criterion
     */
    public CriterionCheck noDuplicatedCodeCriterion() {
        return new AdapterCheck(CriterionDescriptors.noDuplicatedCode(), List.of(
                new NoDuplicatedCodeAdapter(ProgrammingLanguage.JAVA, "java", Set.of(".java"), cpd),
                new NoDuplicatedCodeAdapter(ProgrammingLanguage.JAVASCRIPT, "ecmascript", Set.of(".js"), cpd),
                new NoDuplicatedCodeAdapter(ProgrammingLanguage.TYPESCRIPT, "typescript", Set.of(".ts"), cpd),
                NoDuplicatedCodeAdapter.forCSharp(Set.of(".cs"))),
                Map.of());
    }

    /**
     * Inheritance and polymorphism; Java is read with JavaParser.
     * @return the criterion
     */
    public CriterionCheck inheritancePolymorphismCriterion() {
        return new AdapterCheck(CriterionDescriptors.inheritancePolymorphism(),
                List.of(new InheritanceJavaAdapter(),
                new JsAdapter(Applicability.PARTIAL,
                        "Las interfaces y las clases abstractas no existen en JavaScript; sólo se cuenta extends",
                        JsCriteria::inheritance),
                new JsAdapter(TS, Applicability.APPLICABLE, "", JsCriteria::typescriptInheritance),
                new CSharpAdapter(Applicability.PARTIAL, CSHARP_PARTIAL_INHERITANCE, CSharpCriteria::inheritance)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * Tests written by the student; Java is read with JavaParser.
     * @return the criterion
     */
    public CriterionCheck studentTestsCriterion() {
        return new AdapterCheck(CriterionDescriptors.studentTests(), List.of(new StudentTestsJavaAdapter(),
                new JsAdapter(Applicability.APPLICABLE, "", JsCriteria::studentTests),
                new JsAdapter(TS, Applicability.APPLICABLE, "", JsCriteria::studentTests),
                new CSharpAdapter(Applicability.APPLICABLE, "", CSharpCriteria::studentTests)),
                Map.of(), NO_RULES, TYPESCRIPT_ADDED);
    }

    /**
     * Count of a text or a regular expression, protected against ReDoS.
     * @return the criterion
     */
    public CriterionCheck textCountCriterion() {
        SafeRegex guard = new SafeRegex();
        List<TextCountAdapter> adapters = Arrays.stream(ProgrammingLanguage.values()).filter(ProgrammingLanguage::isCodeLanguage)
                .map(language -> new TextCountAdapter(language, guard)).toList();
        return new AdapterCheck(CriterionDescriptors.textCount(), new ArrayList<>(adapters), Map.of(),
                CriteriaConfiguration::textProblems);
    }

    /**
     * The endpoints a web backend has to declare; read in Java and C#.
     * @return the criterion
     */
    public CriterionCheck requiredEndpointsCriterion() {
        return new AdapterCheck(CriterionDescriptors.requiredEndpoints(),
                List.of(new EndpointsAdapter(ProgrammingLanguage.JAVA), new EndpointsAdapter(ProgrammingLanguage.CSHARP)),
                Map.of(ProgrammingLanguage.JAVASCRIPT, NO_ENDPOINTS, ProgrammingLanguage.TYPESCRIPT, NO_ENDPOINTS),
                CriteriaConfiguration::endpointProblems);
    }

    private static Map<String, String> endpointProblems(Map<String, Object> params) {
        @SuppressWarnings("unchecked")
        List<String> entries = (List<String>) params.get("endpoints");
        for (String entry : entries) {
            if (Routes.parse(entry).isEmpty()) {
                return Map.of("endpoints", "'" + entry + "' no es un endpoint válido; se escribe como método y "
                        + "camino, por ejemplo GET /students");
            }
        }
        return Map.of();
    }

    /**
     * SQL: no SELECT *.
     * @return the criterion
     */
    public CriterionCheck sqlNoSelectStarCriterion() {
        return new SqlCriterionCheck(CriterionDescriptors.sqlNoSelectStar(), SqlCriteria::noSelectStar,
                params -> Map.of());
    }

    /**
     * SQL: JOIN ... ON instead of a comma in the FROM.
     * @return the criterion
     */
    public CriterionCheck sqlExplicitJoinsCriterion() {
        return new SqlCriterionCheck(CriterionDescriptors.sqlExplicitJoins(), SqlCriteria::explicitJoins,
                params -> Map.of());
    }

    /**
     * SQL: meaningful aliases.
     * @return the criterion
     */
    public CriterionCheck sqlClearAliasesCriterion() {
        return new SqlCriterionCheck(CriterionDescriptors.sqlClearAliases(), SqlCriteria::clearAliases,
                params -> Map.of());
    }

    /**
     * SQL: clauses the assignment requires.
     * @return the criterion
     */
    public CriterionCheck sqlRequiredClausesCriterion() {
        return new SqlCriterionCheck(CriterionDescriptors.sqlRequiredClauses(), SqlCriteria::requiredClauses,
                params -> unknownItems("required_clauses", params, SqlCriteria.CLAUSES));
    }

    /**
     * SQL: constructs the assignment forbids.
     * @return the criterion
     */
    public CriterionCheck sqlForbiddenConstructsCriterion() {
        return new SqlCriterionCheck(CriterionDescriptors.sqlForbiddenConstructs(), SqlCriteria::forbiddenConstructs,
                params -> unknownItems("forbidden_constructs", params, SqlCriteria.CONSTRUCTS));
    }

    private static Map<String, String> unknownItems(String id, Map<String, Object> params, List<String> allowed) {
        @SuppressWarnings("unchecked")
        List<String> values = (List<String>) params.get(id);
        for (String value : values) {
            String normalized = value.strip().toUpperCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
            if (!normalized.isEmpty() && !allowed.contains(normalized)) {
                return Map.of(id, "'" + value + "' no es válido; las opciones son: " + String.join(", ", allowed));
            }
        }
        return Map.of();
    }

    private static Map<String, String> textProblems(Map<String, Object> params) {
        Map<String, String> problems = new LinkedHashMap<>();
        String pattern = String.valueOf(params.get("pattern"));
        if (!pattern.isEmpty()) {
            String problem = SafeRegex.problem(pattern, Boolean.TRUE.equals(params.get("use_regex")));
            if (problem != null) {
                problems.put("pattern", problem);
            }
        }
        problems.putAll(globProblems(Map.of("required_files", params.get("file_globs"), "forbidden_files", List.of())));
        if (problems.containsKey("required_files")) {
            problems.put("file_globs", problems.remove("required_files"));
        }
        if (((Number) params.get("min_count")).intValue() > ((Number) params.get("max_count")).intValue()) {
            problems.put("min_count", "El mínimo no puede ser mayor que el máximo");
        }
        return problems;
    }

    /**
     * Project structure: required and forbidden files.
     * @return the criterion
     */
    public CriterionCheck projectStructureCriterion() {
        // "es" is the authoring locale of the catalog descriptor (Spanish source of truth); the texts are
        // localized on read through CriterionDescriptorMessages, so no request language belongs here.
        CriterionDescriptor skeleton = new CriterionDescriptor("project_structure",
                CriterionDescriptorMessages.name("project_structure", "es"),
                CriterionDescriptorMessages.description("project_structure", "es"),
                Category.PROJECT, Importance.LOW, List.of(
                        ParamSpec.list("required_files", "Archivos requeridos",
                                "Patrones de archivos que tienen que existir; * no cruza carpetas y ** sí",
                                "README.md", MAX_GLOBS, List.of()),
                        ParamSpec.list("forbidden_files", "Archivos prohibidos",
                                "Patrones de archivos o carpetas (terminadas en /) que no deben entregarse",
                                "target/", MAX_GLOBS, List.of())),
                List.of());
        List<ProjectStructureAdapter> adapters = Arrays.stream(ProgrammingLanguage.values()).filter(ProgrammingLanguage::isCodeLanguage)
                .map(ProjectStructureAdapter::new).toList();
        return new AdapterCheck(skeleton, new ArrayList<>(adapters), Map.of(), CriteriaConfiguration::globProblems);
    }

    private static Map<String, String> globProblems(Map<String, Object> params) {
        Map<String, String> problems = new LinkedHashMap<>();
        for (String id : List.of("required_files", "forbidden_files")) {
            @SuppressWarnings("unchecked")
            List<String> patterns = (List<String>) params.get(id);
            for (String pattern : patterns) {
                String problem = Globs.problem(pattern);
                if (problem != null) {
                    problems.put(id, problem + ": '" + pattern + "'");
                }
            }
        }
        return problems;
    }
}
