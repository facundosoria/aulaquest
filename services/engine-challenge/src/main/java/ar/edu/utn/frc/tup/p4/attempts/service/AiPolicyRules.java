package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;

/**
 * Effective AI assistance policy of an attempt (contract 04, {@code engine_rule}).
 *
 * <p>{@code effective = llmAllowed ? (nodePolicy ?? tutorMode ?? SOCRATIC_TUTOR) : NONE}. The node policy is
 * the teacher's choice for that node (a node policy of NONE turns the AI off there); without one the node
 * inherits the tutor type of the challenge. There is no ceiling and no exam special case.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class AiPolicyRules {

    private AiPolicyRules() {
    }

    /** Effective policy frozen in the attempt.
     * @param llmAllowed effective AI permission: challenge, node and cohort combined
     * @param nodePolicy policy the node grants, or null when the node inherits the challenge
     * @param tutorMode tutor type the pinned challenge version grants, or null when it grants none
     * @return the effective policy
     */
    public static AiPolicy effective(boolean llmAllowed, AiPolicy nodePolicy, AiPolicy tutorMode) {
        if (!llmAllowed) {
            return AiPolicy.NONE;
        }
        if (nodePolicy != null) {
            return nodePolicy;
        }
        return tutorMode == null ? AiPolicy.SOCRATIC_TUTOR : tutorMode;
    }

    /** Mode of the attempt.
     * @param isExam whether the attempt is an exam
     * @return ASSESSMENT for an exam, PRACTICE otherwise
     */
    public static AttemptMode mode(boolean isExam) {
        return isExam ? AttemptMode.ASSESSMENT : AttemptMode.PRACTICE;
    }
}
