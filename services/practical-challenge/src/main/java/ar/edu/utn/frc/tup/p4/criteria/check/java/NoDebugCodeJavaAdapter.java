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
import java.util.List;
import java.util.Map;

/**
 * No debugging code in Java.
 *
 * <p>The violations are console output ({@code SystemPrintln}) and {@code printStackTrace}
 * ({@code AvoidPrintStackTrace}). The score loses 10 points per violation, down to zero. A rubric for a
 * console exercise can allow the output inside {@code main}, which is the default, because there the
 * output is the program and not a leftover.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NoDebugCodeJavaAdapter implements LanguageAdapter {

    /** Points lost per violation. */
    private static final int POINTS_PER_VIOLATION = 10;

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public NoDebugCodeJavaAdapter(PmdEngine pmd) {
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
        boolean allowInMain = input.bool("allow_in_main");
        List<PmdRule> rules = List.of(PmdRule.of("bestpractices", "SystemPrintln"),
                PmdRule.of("bestpractices", "AvoidPrintStackTrace"));
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = new ArrayList<>();
        for (PmdViolation violation : result.violations()) {
            if (!(allowInMain && insideMain(project, violation))) {
                findings.add(new Evidence(violation.file(), violation.line(), violation.rule(),
                        "SystemPrintln".equals(violation.rule())
                                ? "Hay una salida por consola (System.out o System.err) que parece de depuración"
                                : "Se usa printStackTrace(); registrá o relanzá el error"));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add(allowInMain ? "La salida por consola dentro de main se acepta"
                : "La salida por consola se considera depuración en cualquier método");
        interpretation.add("Puntaje: 100 menos " + POINTS_PER_VIOLATION + " puntos por cada uso, hasta 0");
        return JavaCriterionSupport.completed(JavaCriterionSupport.discount(findings.size(), POINTS_PER_VIOLATION),
                findings, interpretation, measures);
    }

    private boolean insideMain(JavaProject project, PmdViolation violation) {
        return project.functionAt(violation.file(), violation.line())
                .filter(span -> span.node() instanceof MethodDeclaration method && method.isStatic()
                        && "main".equals(method.getNameAsString()))
                .isPresent();
    }
}
