package ar.edu.utn.frc.tup.p4.bugfix.application;

/** Immutable versions used to grade one bug-fixing attempt.
 * @param templateSha verified template commit
 * @param testsSha hidden-tests commit
 * @param baselineId baseline run identifier
 * @param typeRuleVersion grading rule version pinned to the attempt, null for the historical rule
 */
@SuppressWarnings("PMD.CommentSize")
public record BugFixEvaluationReferences(String templateSha, String testsSha, String baselineId,
        Integer typeRuleVersion) {

    /**
     * References that do not pin a rule version, so they are graded with the historical rule.
     * @param template verified template commit
     * @param tests hidden-tests commit
     * @param baseline baseline run identifier
     */
    public BugFixEvaluationReferences(String template, String tests, String baseline) {
        this(template, tests, baseline, null);
    }
}
