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
 * No dead code in Java.
 *
 * <p>The units are the declarations that can be left unused: private fields, local variables, private
 * methods, parameters and imports, each kind only if the rubric switches it on. A unit breaks the
 * criterion when PMD finds it is never used ({@code UnusedPrivateField}, {@code UnusedLocalVariable},
 * {@code UnusedPrivateMethod}, {@code UnusedFormalParameter}, {@code UnnecessaryImport}). The score
 * is the percentage of declarations that are used.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public final class NoDeadCodeJavaAdapter implements LanguageAdapter {

    /** Name between single quotes in a PMD message. */
    private static final Pattern QUOTED = Pattern.compile("'([^']+)'");

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public NoDeadCodeJavaAdapter(PmdEngine pmd) {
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
        List<PmdRule> rules = new ArrayList<>();
        int units = 0;
        if (input.bool("check_fields")) {
            rules.add(PmdRule.of("bestpractices", "UnusedPrivateField"));
            units += project.fields(true).size();
        }
        if (input.bool("check_variables")) {
            rules.add(PmdRule.of("bestpractices", "UnusedLocalVariable"));
            units += project.locals().size();
        }
        if (input.bool("check_methods")) {
            rules.add(PmdRule.of("bestpractices", "UnusedPrivateMethod"));
            units += project.privateMethods().size();
        }
        if (input.bool("check_parameters")) {
            rules.add(PmdRule.with("bestpractices", "UnusedFormalParameter", "checkAll", "true"));
            units += project.usableParameters().size();
        }
        if (input.bool("check_imports")) {
            rules.add(PmdRule.of("codestyle", "UnnecessaryImport"));
            units += project.imports().size();
        }
        if (rules.isEmpty()) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de código muerto habilitada");
        }
        if (units == 0) {
            return CriterionOutcome.notApplicable("El proyecto no declara nada que pueda quedar sin uso");
        }
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (PmdViolation violation : result.violations()) {
            if (isImposed(project, violation)) {
                continue;
            }
            broken.add(violation.file() + ":" + violation.line() + ":" + violation.rule() + ":" + violation.message());
            findings.add(new Evidence(violation.file(), violation.line(), violation.rule(),
                    message(violation)));
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("declarations", String.valueOf(units));
        measures.put("unused", String.valueOf(Math.min(units, broken.size())));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add("Puntaje: porcentaje de campos privados, variables, métodos privados, parámetros e "
                + "imports (los que están habilitados) que se usan");
        return JavaCriterionSupport.completed(JavaCriterionSupport.proportion(units, broken.size()), findings,
                interpretation, measures);
    }

    private boolean isImposed(JavaProject project, PmdViolation violation) {
        return "UnusedFormalParameter".equals(violation.rule())
                && project.functionAt(violation.file(), violation.line())
                        .filter(span -> span.node() instanceof MethodDeclaration method
                                && project.signatureIsImposed(method)).isPresent();
    }

    private String message(PmdViolation violation) {
        Matcher quoted = QUOTED.matcher(violation.message());
        String name = quoted.find() ? quoted.group(1).replaceAll("\\(.*\\)$", "") : violation.message();
        return switch (violation.rule()) {
            case "UnusedPrivateField" -> "El atributo privado '" + name + "' nunca se usa";
            case "UnusedLocalVariable" -> "La variable local '" + name + "' nunca se usa";
            case "UnusedPrivateMethod" -> "El método privado '" + name + "' nunca se llama";
            case "UnusedFormalParameter" -> "El parámetro '" + name + "' nunca se usa";
            default -> "El import '" + name + "' no hace falta";
        };
    }
}
