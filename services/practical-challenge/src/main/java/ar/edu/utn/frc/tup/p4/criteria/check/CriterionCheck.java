package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;

import java.util.Map;

/**
 * A semantic criterion a rubric can include, independent of the language and of the tool
 * that measures it. The set of checks is closed: a rubric can only choose among them.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CriterionCheck {

    /**
     * Describes the criterion for the catalog.
     * @return the descriptor, with the support of every language
     */
    CriterionDescriptor descriptor();

    /**
     * Problems the criterion finds in parameters that already have a valid type and range, such as an
     * unusable pattern. Checked when a rubric is validated, never at evaluation time.
     * @param params the parameters, with the defaults filled in
     * @return the explanation in Spanish of every bad parameter, by id; empty if all are usable
     */
    default Map<String, String> paramProblems(Map<String, Object> params) {
        return Map.of();
    }

    /**
     * Evaluates one solution. It is deterministic: the same input gives the same outcome.
     * @param input the language, the files and the validated parameters
     * @return the outcome; it never throws
     */
    CriterionOutcome evaluate(CheckInput input);
}
