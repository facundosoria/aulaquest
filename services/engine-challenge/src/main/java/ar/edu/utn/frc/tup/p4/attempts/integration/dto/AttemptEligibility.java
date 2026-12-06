package ar.edu.utn.frc.tup.p4.attempts.integration.dto;

import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.model.OpeningOverrides;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import java.time.Instant;
import java.util.UUID;

/** Roadmap decision without exposing its transport response type.
 * Mandatory flag, attempt type, exam flag and node parameters are server-to-server data from the gate.
 * @param eligible whether Roadmap allows the opening
 * @param reason denial reason when the student is not eligible
 * @param isMandatory whether the node is mandatory in this course, or null
 * @param attemptType type Roadmap decides for the node, or null if absent
 * @param nodeParameters node-level challenge parameters (#302), or null when unreported
 * @param isExam whether Roadmap reports an exam node, or null
 * @param dateRestricted whether the denial is the node date restriction
 * @param aiAllowed effective node AI policy, or null when Roadmap does not report it
 * @param courseSectionId Cursos section Roadmap reports the node is anchored to, or null when unreported
 * @param aiPolicy node AI assistance level Roadmap reports (gate v1.9), or null when it predates it
 * @param studentExceptionUntil closing instant of the student's exception (gate {@code effective_until} when
 *     the exception carries {@code available_until}), or null when the student has none
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptEligibility(boolean eligible, String reason, Boolean isMandatory, AttemptType attemptType,
        NodeCustomParameters nodeParameters, Boolean isExam, boolean dateRestricted, Boolean aiAllowed,
        UUID courseSectionId, String aiPolicy, Instant studentExceptionUntil) {

    /** Creates a decision without a reported mandatory flag or attempt type.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue) {
        this(eligibleValue, reasonValue, null, null, null, null);
    }

    /** Creates a decision without a reported attempt type.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, null, null, null);
    }

    /** Creates a decision without reported node parameters or exam flag.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     * @param attemptTypeValue type Roadmap decides for the node, or null
     */
    public AttemptEligibility(
            boolean eligibleValue, String reasonValue, Boolean isMandatoryValue, AttemptType attemptTypeValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, null, null);
    }

    /** Creates a decision without reported node parameters.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     * @param attemptTypeValue type Roadmap decides for the node, or null
     * @param isExamValue whether Roadmap reports an exam node, or null
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            AttemptType attemptTypeValue, Boolean isExamValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, null, isExamValue);
    }

    /** Creates a decision without a top-level exam flag.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     * @param attemptTypeValue type Roadmap decides for the node, or null
     * @param parametersValue node-level challenge parameters, or null
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            AttemptType attemptTypeValue, NodeCustomParameters parametersValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, null);
    }

    /** Creates a decision without the date-restriction flag.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     * @param attemptTypeValue type Roadmap decides for the node, or null
     * @param parametersValue node-level challenge parameters, or null
     * @param isExamValue whether Roadmap reports an exam node, or null
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            AttemptType attemptTypeValue, NodeCustomParameters parametersValue, Boolean isExamValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, isExamValue, false);
    }

    /** Creates a decision without a reported node AI policy.
     * @param eligibleValue whether Roadmap allows the opening
     * @param reasonValue denial reason, or null
     * @param isMandatoryValue whether the node is mandatory in this course, or null
     * @param attemptTypeValue type Roadmap decides for the node, or null
     * @param parametersValue node-level challenge parameters, or null
     * @param isExamValue whether Roadmap reports an exam node, or null
     * @param dateRestrictedValue whether the denial is the node date restriction
     */
    public AttemptEligibility(boolean eligibleValue, String reasonValue, Boolean isMandatoryValue,
            AttemptType attemptTypeValue, NodeCustomParameters parametersValue, Boolean isExamValue,
            boolean dateRestrictedValue) {
        this(eligibleValue, reasonValue, isMandatoryValue, attemptTypeValue, parametersValue, isExamValue,
                dateRestrictedValue, null, null, null, null);
    }

    /** Node parameters to apply, never null.
     * @return the reported node parameters, or the no-override instance
     */
    public NodeCustomParameters nodeParametersOrNone() {
        return nodeParameters == null ? NodeCustomParameters.NONE : nodeParameters;
    }

    /** Gate decisions the opening freezes with the attempt (#302).
     * @return the reported obligatoriness, node parameters, exam flag and node AI policy as opening overrides
     */
    public OpeningOverrides overrides() {
        return new OpeningOverrides(isMandatory, nodeParametersOrNone(), isExam, null, aiAllowed,
                courseSectionId, AiPolicy.reported(aiPolicy, aiAllowed), studentExceptionUntil);
    }
}
