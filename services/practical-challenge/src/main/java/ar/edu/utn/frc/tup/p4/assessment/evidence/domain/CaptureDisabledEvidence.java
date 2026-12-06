package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.util.List;

/**
 * What counts as firm proof that the capture of the IDE was disabled: a {@code CAPTURE_INTERRUPTED} event
 * of the capture extension whose reason says it was disabled, or that it stopped while the student kept
 * editing. A plain lost heartbeat is not proof (hung IDE, reload, suspended machine) and is excluded.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CaptureDisabledEvidence {

    /** Component of the capture extension of the IDE. */
    public static final String COMPONENT = "ide-capture-extension";

    /** Another extension saw the capture extension disabled. */
    public static final String REASON_EXTENSION_DISABLED = "extension-disabled";

    /**
     * The heartbeat stopped while the agent watcher kept seeing file changes. NOT firm proof: an npm
     * install, a code generator or Git can change files with nobody at the keyboard while the editor
     * hangs, so it is a review signal and never fails the attempt.
     */
    public static final String REASON_HEARTBEAT_LOST_WHILE_EDITING = "heartbeat-lost-while-editing";

    /** Reasons that are firm proof: only another TPI extension seeing the capture extension disabled. */
    public static final List<String> FIRM_REASONS = List.of(REASON_EXTENSION_DISABLED);

    /** First consent version that discloses the automatic failing grade; older sessions keep only the signal. */
    public static final int SANCTION_CONSENT_VERSION = 7;

    private CaptureDisabledEvidence() {
    }

    /**
     * Tells whether a capture interruption is firm proof of a disabled capture.
     * @param component the component that reported the interruption
     * @param reason the reason of the interruption
     * @return true for the capture extension with a firm reason
     */
    public static boolean isFirm(String component, String reason) {
        return COMPONENT.equals(component) && reason != null && FIRM_REASONS.contains(reason);
    }
}
