package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;

import java.util.List;
import java.util.stream.Collectors;

/**
 * What a deterministic criterion of the plan found, told to the student: the first findings with their
 * location and how many more there were. It is the same text the student already reads from that criterion in
 * the correction; it never carries code or test data.
 */
@SuppressWarnings({"PMD.CommentSize"})
final class GradingPlanStudentEvidence {

    /** Findings that are named; the rest are only counted. */
    static final int MAX_NAMED = 3;

    private GradingPlanStudentEvidence() {
    }

    /**
     * Builds the text of what was found.
     * @param evidence findings of the criterion, already bounded by the criterion
     * @param total how many findings there were before bounding them
     * @return the text, or null when the criterion found nothing to report
     */
    static String of(List<Evidence> evidence, int total) {
        if (evidence == null || evidence.isEmpty()) {
            return null;
        }
        String named = evidence.stream().limit(MAX_NAMED).map(GradingPlanStudentEvidence::describe)
                .collect(Collectors.joining("; "));
        int more = Math.max(total, evidence.size()) - Math.min(MAX_NAMED, evidence.size());
        String text = more > 0 ? named + "; y " + more + " hallazgo(s) más." : named + ".";
        return text.length() <= GradingPlanLimits.EVIDENCE_LENGTH ? text
                : text.substring(0, GradingPlanLimits.EVIDENCE_LENGTH - 1) + "…";
    }

    private static String describe(Evidence finding) {
        String where = finding.file() == null ? "" : " (" + finding.file()
                + (finding.line() == null ? "" : ":" + finding.line()) + ")";
        return finding.message() + where;
    }
}
