package ar.edu.utn.frc.tup.p4.criteria.eval;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * What one criterion of the rubric gave on one solution: its state, its score and the evidence that
 * explains it, with the exact tool and version that produced it.
 *
 * @param criterionId stable id of the criterion
 * @param name short name, in Spanish
 * @param status state of the criterion
 * @param score 0 to 100, present only when the criterion is COMPLETED
 * @param weightInBlock percentage of the criteria block the rubric gives it
 * @param coverage how fully the language adapter covers the criterion
 * @param evidence findings, capped
 * @param totalFindings how many findings there were before the cap
 * @param interpretation how the criterion was read: files, thresholds, what was counted
 * @param measures raw numbers behind the score
 * @param tool name of the tool
 * @param toolVersion exact version of the tool
 * @param reason why the criterion is pending or not applicable
 */
@SuppressWarnings("PMD.CommentSize")
public record CriterionResult(String criterionId, String name, CriterionStatus status, BigDecimal score,
        BigDecimal weightInBlock, Applicability coverage, List<Evidence> evidence, int totalFindings,
        List<String> interpretation, Map<String, String> measures, String tool, String toolVersion, String reason) {
}
