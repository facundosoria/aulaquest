package ar.edu.utn.frc.tup.p4.criteria.check.js;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.function.BiFunction;

/**
 * Adapter of a criterion for JavaScript. It parses the solution with tree-sitter and hands the project to
 * the logic of the criterion; a solution over the limits leaves the criterion pending, and one without
 * JavaScript files does not apply.
 */
@SuppressWarnings("PMD.CommentSize")
public final class JsAdapter implements LanguageAdapter {

    /** How fully the adapter covers the criterion. */
    private final Applicability coverage;

    /** What the adapter leaves out. */
    private final String limitation;

    /** The measurement. */
    private final BiFunction<CheckInput, JsProject, CriterionOutcome> logic;

    /** The dialect the adapter reads: JavaScript or TypeScript. */
    private final JsProject.Dialect dialect;

    /**
     * Creates the adapter.
     * @param applicability applicable, or partial if only a part of the criterion is measured
     * @param note what the adapter leaves out; empty if nothing
     * @param measurement the measurement over the parsed project
     */
    public JsAdapter(Applicability applicability, String note,
            BiFunction<CheckInput, JsProject, CriterionOutcome> measurement) {
        this(JsProject.Dialect.JAVASCRIPT, applicability, note, measurement);
    }

    /**
     * Creates the adapter for a dialect.
     * @param readDialect JavaScript or TypeScript
     * @param applicability applicable, or partial if only a part of the criterion is measured
     * @param note what the adapter leaves out; empty if nothing
     * @param measurement the measurement over the parsed project
     */
    public JsAdapter(JsProject.Dialect readDialect, Applicability applicability, String note,
            BiFunction<CheckInput, JsProject, CriterionOutcome> measurement) {
        this.dialect = readDialect;
        this.coverage = applicability;
        this.limitation = note;
        this.logic = measurement;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return dialect.language();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return coverage;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return limitation;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        JsProject project;
        try {
            project = JsProject.of(input.files(), dialect);
        } catch (StaticAnalysisUnavailableException unavailable) {
            return CriterionOutcome.pending(unavailable.getMessage(), JsProject.TOOL, JsProject.version());
        }
        if (project.isEmpty()) {
            return CriterionOutcome.notApplicable("No hay archivos " + dialect.label() + " para analizar");
        }
        return logic.apply(input, project);
    }
}
