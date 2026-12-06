package ar.edu.utn.frc.tup.p4.attempts.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import java.time.Instant;
import java.util.UUID;

/**
 * Gate-reported opening decisions that do not come from the pinned challenge version
 * (#302). The Roadmap eligibility gate is the only source: the student's request body
 * decides nothing (G09-HU39, issue #323), so these values are safe to freeze with the
 * attempt when it opens.
 *
 * @param isMandatory gate-reported obligatoriness, or null when unreported
 * @param nodeParameters node-level parameter overrides, never null after normalization
 * @param isExam gate-reported exam flag forwarded to provisioning, or null when unreported
 * @param availabilityWindow dates the challenge is open on its Roadmap node, never null
 * @param aiAllowed gate-reported effective node AI policy (Roadmap #332), or null when unreported
 * @param courseSectionId gate-reported course section (#462), or null when unreported
 * @param nodeAiPolicy gate-reported node AI assistance level, derived from {@code ai_allowed} when the gate
 *     predates {@code ai_policy}, or null when the gate reports neither
 * @param studentExceptionUntil closing instant of the student's own exception (teacher reopening), or null
 *     when the student has none; when set it replaces the cohort closing and the version due date as the
 *     end of the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record OpeningOverrides(Boolean isMandatory, NodeCustomParameters nodeParameters, Boolean isExam,
        AttemptAvailabilityWindow availabilityWindow, Boolean aiAllowed,
        UUID courseSectionId, AiPolicy nodeAiPolicy, Instant studentExceptionUntil) {

    /** Canonical instance for a gate that reports no opening decisions. */
    public static final OpeningOverrides NONE = new OpeningOverrides(
            null, NodeCustomParameters.NONE, null, AttemptAvailabilityWindow.UNRESTRICTED, null, null, null, null);

    /** Normalizes absent values to the no-override instance. */
    public OpeningOverrides {
        nodeParameters = nodeParameters == null ? NodeCustomParameters.NONE : nodeParameters;
        availabilityWindow = availabilityWindow == null
                ? AttemptAvailabilityWindow.UNRESTRICTED : availabilityWindow;
    }

    /** Creates decisions without a top-level exam flag.
     * @param mandatory gate-reported obligatoriness, or null
     * @param parameters node-level parameter overrides, or null
     */
    public OpeningOverrides(Boolean mandatory, NodeCustomParameters parameters) {
        this(mandatory, parameters, null, null);
    }

    /** Creates decisions without a Roadmap window.
     * @param mandatory gate-reported obligatoriness, or null
     * @param parameters node-level parameter overrides, or null
     * @param exam gate-reported exam flag, or null
     */
    public OpeningOverrides(Boolean mandatory, NodeCustomParameters parameters, Boolean exam) {
        this(mandatory, parameters, exam, null, null);
    }

    /** Creates decisions without a reported node AI policy.
     * @param mandatory gate-reported obligatoriness, or null
     * @param parameters node-level parameter overrides, or null
     * @param exam gate-reported exam flag, or null
     * @param window node availability window, or null when unreported
     */
    public OpeningOverrides(Boolean mandatory, NodeCustomParameters parameters, Boolean exam,
            AttemptAvailabilityWindow window) {
        this(mandatory, parameters, exam, window, null);
    }

    /** Creates decisions without a reported course section or node AI policy.
     * @param mandatory gate-reported obligatoriness, or null
     * @param parameters node-level parameter overrides, or null
     * @param exam gate-reported exam flag, or null
     * @param window node availability window, or null when unreported
     * @param ai gate-reported effective node AI policy, or null
     */
    public OpeningOverrides(Boolean mandatory, NodeCustomParameters parameters, Boolean exam,
            AttemptAvailabilityWindow window, Boolean ai) {
        this(mandatory, parameters, exam, window, ai, null, null);
    }

    /** Creates decisions without a student exception closing instant.
     * @param mandatory gate-reported obligatoriness, or null
     * @param parameters node-level parameter overrides, or null
     * @param exam gate-reported exam flag, or null
     * @param window node availability window, or null when unreported
     * @param ai gate-reported effective node AI policy, or null
     * @param courseSectionIdValue gate-reported course section, or null
     * @param nodeAiPolicyValue gate-reported node AI assistance level, or null
     */
    public OpeningOverrides(Boolean mandatory, NodeCustomParameters parameters, Boolean exam,
            AttemptAvailabilityWindow window, Boolean ai, UUID courseSectionIdValue, AiPolicy nodeAiPolicyValue) {
        this(mandatory, parameters, exam, window, ai, courseSectionIdValue, nodeAiPolicyValue, null);
    }

    /** Copies these decisions with the window Roadmap resolved for the opening.
     * @param window node availability window, or null when unreported
     * @return decisions carrying the window
     */
    public OpeningOverrides withWindow(AttemptAvailabilityWindow window) {
        return new OpeningOverrides(isMandatory, nodeParameters, isExam, window, aiAllowed,
                courseSectionId, nodeAiPolicy, studentExceptionUntil);
    }
}
