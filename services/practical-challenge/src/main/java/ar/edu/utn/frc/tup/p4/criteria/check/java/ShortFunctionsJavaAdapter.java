package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdEngine;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdResult;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdRule;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaMetrics;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.github.javaparser.ast.body.MethodDeclaration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Short and simple functions in Java.
 *
 * <p>Every method and constructor is a unit. A unit breaks the criterion when it has more statements
 * than allowed ({@code NcssCount}), more parameters ({@code ExcessiveParameterList}), more decision
 * points ({@code CyclomaticComplexity}) or deeper nesting of control flow (the same measure the
 * complexity dimension uses). The score is the percentage of functions that break none of the limits.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public final class ShortFunctionsJavaAdapter implements LanguageAdapter {

    /** Rule id of the nesting check, which is not a PMD rule. */
    private static final String NESTING_RULE = "NestingDepth";

    /** A threshold no class can reach, to leave the class-level reports of a rule out. */
    private static final String UNREACHABLE = "1000000";

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public ShortFunctionsJavaAdapter(PmdEngine pmd) {
        this.engine = pmd;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return ProgrammingLanguage.JAVA;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return Applicability.APPLICABLE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return "";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        JavaProject project = JavaProject.of(input.files());
        if (project.isEmpty()) {
            return CriterionOutcome.notApplicable(JavaCriterionSupport.NO_JAVA);
        }
        List<JavaProject.Span> functions = project.functions();
        if (functions.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara funciones");
        }
        int statements = input.integer("max_statements");
        int nesting = input.integer("max_nesting");
        int params = input.integer("max_params");
        int complexity = input.integer("max_complexity");
        List<PmdRule> rules = List.of(
                new PmdRule("design", "NcssCount", Map.of("methodReportLevel", String.valueOf(statements + 1),
                        "classReportLevel", UNREACHABLE)),
                PmdRule.with("design", "ExcessiveParameterList", "minimum", String.valueOf(params + 1)),
                new PmdRule("design", "CyclomaticComplexity", Map.of("methodReportLevel",
                        String.valueOf(complexity + 1), "classReportLevel", UNREACHABLE)));
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        result.violations().forEach(violation -> project.functionAt(violation.file(), violation.line())
                .ifPresent(function -> {
                    broken.add(key(function));
                    findings.add(new Evidence(violation.file(), violation.line(), violation.rule(),
                            message(violation.rule(), function.name(), violation.message(), statements, params,
                                    complexity)));
                }));
        nestingFindings(functions, nesting, broken, findings);
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("functions", String.valueOf(functions.size()));
        measures.put("functions_over_a_limit", String.valueOf(broken.size()));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add("Límites por función: " + statements + " sentencias, " + nesting + " niveles de "
                + "anidamiento, " + params + " parámetros, complejidad ciclomática " + complexity);
        interpretation.add("Puntaje: porcentaje de funciones que cumplen todos los límites");
        return JavaCriterionSupport.completed(JavaCriterionSupport.proportion(functions.size(), broken.size()),
                findings, interpretation, measures);
    }

    private void nestingFindings(List<JavaProject.Span> functions, int limit, Set<String> broken,
            List<Evidence> findings) {
        for (JavaProject.Span function : functions) {
            if (function.node() instanceof MethodDeclaration method) {
                JavaMetrics.Nesting nesting = JavaMetrics.nestingOf(method);
                if (nesting.depth() > limit) {
                    broken.add(key(function));
                    findings.add(new Evidence(function.file(), nesting.line(), NESTING_RULE, "La función '"
                            + function.name() + "' anida " + nesting.depth() + " niveles de control (máximo "
                            + limit + ")"));
                }
            }
        }
    }

    private String key(JavaProject.Span function) {
        return function.file() + ":" + function.begin();
    }

    private String message(String rule, String function, String pmd, int statements, int params, int complexity) {
        return switch (rule) {
            case "NcssCount" -> "La función '" + function + "' tiene " + JavaCriterionSupport.lastNumber(pmd, 0)
                    + " sentencias (máximo " + statements + ")";
            case "ExcessiveParameterList" -> "La función '" + function + "' recibe "
                    + JavaCriterionSupport.firstNumber(pmd, 0) + " parámetros (máximo " + params + ")";
            default -> "La función '" + function + "' tiene complejidad ciclomática "
                    + JavaCriterionSupport.lastNumber(pmd, 0) + " (máximo " + complexity + ")";
        };
    }
}
