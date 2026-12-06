package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects the findings of one rule. A rule never drops a finding: the engine counts every one of them to derive the
 * outcome and only then bounds how many details the report shows, always keeping the most severe first. Capping here
 * would let a pile of warnings push a blocking error out of the report.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
final class Findings {

    /** Findings collected so far. */
    private final List<TemplateDiagnostic> found = new ArrayList<>();

    void add(TemplateDiagnostic diagnostic) {
        found.add(diagnostic);
    }

    List<TemplateDiagnostic> done() {
        return List.copyOf(found);
    }
}
