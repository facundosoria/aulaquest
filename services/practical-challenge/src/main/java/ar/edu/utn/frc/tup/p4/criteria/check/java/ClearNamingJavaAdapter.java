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
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdViolation;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.github.javaparser.ast.body.MethodDeclaration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Clear names and conventions in Java.
 *
 * <p>Every named declaration is a unit: classes, methods, fields, local variables and parameters. A
 * unit breaks the criterion when its name does not follow the Java convention (the five
 * {@code *NamingConventions} rules of PMD) or is shorter than the minimum, unless the name is in the
 * list of short names that are accepted ({@code i}, {@code j}, {@code x}...). PMD already leaves out
 * the variables of loops, catch blocks and lambdas from the short-name rule. The score is the percentage
 * of declarations without a problem.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public final class ClearNamingJavaAdapter implements LanguageAdapter {

    /** Short-name rules, which the allowed list can excuse. */
    private static final Set<String> SHORT_RULES = Set.of("ShortVariable", "ShortMethodName", "ShortClassName");

    /** Name between single quotes in a PMD message. */
    private static final Pattern QUOTED = Pattern.compile("'([^']+)'");

    /** Last word of a PMD message. */
    private static final Pattern LAST_WORD = Pattern.compile("(\\w+)\\W*$");

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public ClearNamingJavaAdapter(PmdEngine pmd) {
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
        int units = project.types().size() + methods(project) + project.fields(false).size()
                + project.locals().size() + project.parameters().size();
        if (units == 0) {
            return CriterionOutcome.notApplicable("El proyecto no declara nombres para revisar");
        }
        int minimum = input.integer("min_name_length");
        Set<String> allowed = Set.copyOf(input.list("allowed_short_names"));
        List<PmdRule> rules = rules(minimum, input.bool("check_conventions"));
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (PmdViolation violation : result.violations()) {
            String name = nameOf(violation);
            if (SHORT_RULES.contains(violation.rule()) && allowed.contains(name)) {
                continue;
            }
            broken.add(violation.file() + ":" + violation.line() + ":" + name);
            findings.add(new Evidence(violation.file(), violation.line(), violation.rule(),
                    message(violation.rule(), name, minimum)));
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("declarations", String.valueOf(units));
        measures.put("declarations_with_a_problem", String.valueOf(Math.min(units, broken.size())));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add("Se revisan clases, métodos, atributos, variables locales y parámetros; largo mínimo "
                + minimum + (input.bool("check_conventions") ? " y convenciones de Java" : ""));
        interpretation.add("Nombres cortos aceptados: " + (allowed.isEmpty() ? "ninguno"
                : String.join(", ", input.list("allowed_short_names"))));
        interpretation.add("Puntaje: porcentaje de declaraciones sin problema");
        return JavaCriterionSupport.completed(JavaCriterionSupport.proportion(units, broken.size()), findings,
                interpretation, measures);
    }

    private int methods(JavaProject project) {
        return (int) project.functions().stream().filter(span -> span.node() instanceof MethodDeclaration).count();
    }

    private List<PmdRule> rules(int minimum, boolean conventions) {
        String length = String.valueOf(minimum);
        List<PmdRule> rules = new ArrayList<>(List.of(
                PmdRule.with("codestyle", "ShortVariable", "minimum", length),
                PmdRule.with("codestyle", "ShortMethodName", "minimum", length),
                PmdRule.with("codestyle", "ShortClassName", "minimum", length)));
        if (conventions) {
            rules.addAll(List.of(PmdRule.of("codestyle", "ClassNamingConventions"),
                    PmdRule.of("codestyle", "MethodNamingConventions"),
                    PmdRule.of("codestyle", "FieldNamingConventions"),
                    PmdRule.of("codestyle", "LocalVariableNamingConventions"),
                    PmdRule.of("codestyle", "FormalParameterNamingConventions")));
        }
        return rules;
    }

    private String nameOf(PmdViolation violation) {
        Matcher quoted = QUOTED.matcher(violation.message());
        if (quoted.find()) {
            return quoted.group(1);
        }
        Matcher last = LAST_WORD.matcher(violation.message());
        return last.find() ? last.group(1) : "?";
    }

    private String message(String rule, String name, int minimum) {
        return switch (rule) {
            case "ShortVariable", "ShortMethodName", "ShortClassName" -> "El nombre '" + name
                    + "' es demasiado corto (mínimo " + minimum + " caracteres)";
            case "ClassNamingConventions" -> "La clase '" + name + "' no sigue la convención PascalCase";
            case "MethodNamingConventions" -> "El método '" + name + "' no sigue la convención camelCase";
            case "FieldNamingConventions" -> "El atributo '" + name
                    + "' no sigue la convención (camelCase; constantes en MAYÚSCULAS_CON_GUIONES_BAJOS)";
            case "LocalVariableNamingConventions" -> "La variable '" + name + "' no sigue la convención camelCase";
            default -> "El parámetro '" + name + "' no sigue la convención camelCase";
        };
    }
}
