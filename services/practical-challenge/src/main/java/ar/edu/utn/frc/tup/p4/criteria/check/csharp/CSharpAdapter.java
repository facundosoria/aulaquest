package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisUnavailableException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;
import java.util.function.BiFunction;

/**
 * Adapter of a criterion for C#. It parses the solution with tree-sitter and hands the project to the
 * logic of the criterion; a solution over the limits leaves the criterion pending, and one without C#
 * files does not apply.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CSharpAdapter implements LanguageAdapter {

    /** How fully the adapter covers the criterion. */
    private final Applicability coverage;

    /** What the adapter leaves out. */
    private final String limitation;

    /** The measurement. */
    private final BiFunction<CheckInput, CSharpProject, CriterionOutcome> logic;

    /**
     * Creates the adapter.
     * @param applicability applicable, or partial if only a part of the criterion is measured
     * @param note what the adapter leaves out; empty if nothing
     * @param measurement the measurement over the parsed project
     */
    public CSharpAdapter(Applicability applicability, String note,
            BiFunction<CheckInput, CSharpProject, CriterionOutcome> measurement) {
        this.coverage = applicability;
        this.limitation = note;
        this.logic = measurement;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return ProgrammingLanguage.CSHARP;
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
        CSharpProject project;
        try {
            project = CSharpProject.of(input.files());
        } catch (StaticAnalysisUnavailableException unavailable) {
            return CriterionOutcome.pending(unavailable.getMessage(), CSharpProject.TOOL, CSharpProject.version());
        }
        if (project.isEmpty()) {
            return CriterionOutcome.notApplicable("No hay archivos C# para analizar");
        }
        List<String> broken = project.files().stream().filter(CSharpProject.CsFile::hasErrors)
                .map(CSharpProject.CsFile::path).toList();
        if (!broken.isEmpty()) {
            return CriterionOutcome.pending("El proyecto no es C# válido: no se puede leer la estructura de "
                    + String.join(", ", broken), CSharpProject.TOOL, CSharpProject.version());
        }
        return logic.apply(input, project);
    }
}
