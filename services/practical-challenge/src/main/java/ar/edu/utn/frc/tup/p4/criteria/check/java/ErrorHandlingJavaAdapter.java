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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Error handling in Java.
 *
 * <p>The score loses 25 points per violation, down to zero, because a solution with no error handling
 * at all has nothing to measure and must not be punished for it. The violations are the empty catch
 * ({@code EmptyCatchBlock}), catching a generic exception such as {@code Exception} or
 * {@code Throwable} ({@code AvoidCatchingGenericException}), throwing a new exception without keeping the
 * original cause ({@code PreserveStackTrace}), and throwing or declaring generic exceptions
 * ({@code AvoidThrowingRawExceptionTypes}, {@code SignatureDeclareThrowsException}). Each one is
 * switched on or off by a parameter.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ErrorHandlingJavaAdapter implements LanguageAdapter {

    /** Points lost per violation. */
    private static final int POINTS_PER_VIOLATION = 25;

    /** Type named by the message about generic catches. */
    private static final Pattern CAUGHT_TYPE = Pattern.compile("catching (\\w+)");

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public ErrorHandlingJavaAdapter(PmdEngine pmd) {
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
        if (input.bool("forbid_empty_catch")) {
            rules.add(PmdRule.of("errorprone", "EmptyCatchBlock"));
        }
        if (input.bool("forbid_catch_generic")) {
            rules.add(PmdRule.of("errorprone", "AvoidCatchingGenericException"));
        }
        if (input.bool("keep_stack_trace")) {
            rules.add(PmdRule.of("bestpractices", "PreserveStackTrace"));
        }
        if (input.bool("forbid_generic_throws")) {
            rules.add(PmdRule.of("design", "AvoidThrowingRawExceptionTypes"));
            rules.add(PmdRule.of("design", "SignatureDeclareThrowsException"));
        }
        if (rules.isEmpty()) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de manejo de errores habilitada");
        }
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = result.violations().stream().map(violation -> new Evidence(violation.file(),
                violation.line(), violation.rule(), message(violation))).toList();
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add("Puntaje: 100 menos " + POINTS_PER_VIOLATION + " puntos por cada problema, hasta 0");
        return JavaCriterionSupport.completed(JavaCriterionSupport.discount(findings.size(), POINTS_PER_VIOLATION),
                findings, interpretation, measures);
    }

    private String message(PmdViolation violation) {
        return switch (violation.rule()) {
            case "EmptyCatchBlock" -> "El bloque catch está vacío: el error se ignora en silencio";
            case "AvoidCatchingGenericException" -> "Se captura " + caughtType(violation.message())
                    + ", una excepción demasiado genérica; capturá la más específica posible";
            case "PreserveStackTrace" -> "Se lanza una excepción nueva sin conservar la causa original";
            case "AvoidThrowingRawExceptionTypes" -> "Se lanza una excepción genérica; usá un tipo más específico";
            default -> "El método declara 'throws Exception' genérico; declará las excepciones concretas";
        };
    }

    private String caughtType(String pmdMessage) {
        Matcher matcher = CAUGHT_TYPE.matcher(pmdMessage);
        return matcher.find() ? matcher.group(1) : "una excepción";
    }
}
