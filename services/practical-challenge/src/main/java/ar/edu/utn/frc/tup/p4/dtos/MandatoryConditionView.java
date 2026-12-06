package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The mandatory condition a bug-fixing or refactoring attempt is graded under, whatever its weights. Public: it
 * carries no test, prompt or threshold, only which kind of condition applies and which version of its rule the
 * attempt was pinned to when it started.
 * @param kind {@code BUG_FIXING} or {@code REFACTORING}
 * @param ruleVersion the version of the rule pinned to the attempt; absent when the attempt follows the historical
 *        rule (an attempt that existed before the rule was versioned) or when the type has no versioned rule
 */
@Schema(name = "MandatoryCondition")
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record MandatoryConditionView(
        @JsonProperty("kind") String kind,
        @JsonProperty("rule_version") Integer ruleVersion) {

    /** Kind of a bug-fixing challenge. */
    public static final String BUG_FIXING = "BUG_FIXING";

    /** Kind of a refactoring challenge. */
    public static final String REFACTORING = "REFACTORING";

    /**
     * Describes the condition of an attempt, decided only by the persisted catalog type of its challenge.
     * @param challenge the challenge of the attempt, with its catalog row
     * @param ruleVersion the rule version pinned to the attempt, or null for the historical rule
     * @return the condition, or null for every other challenge type
     */
    public static MandatoryConditionView of(PracticalChallengeEntity challenge, Integer ruleVersion) {
        if (BugFixGrading.isBugFixing(challenge)) {
            return new MandatoryConditionView(BUG_FIXING, ruleVersion);
        }
        return RefactoringGrading.isRefactoring(challenge) ? new MandatoryConditionView(REFACTORING, null) : null;
    }
}
