package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftPreviewVerdict;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.PreviewFailureStage;

/** Maps retained execution reasons to stable client error codes. */
public final class BugFixPreviewErrors {

    /** Reason retained when the preview exceeds its deadline. */
    public static final String DEADLINE = "The preview did not finish before its deadline; run it again";
    /** Reason retained when Sandbox is unavailable. */
    public static final String UNAVAILABLE = "The sandbox is unavailable; run the preview again";
    /** Reason retained when an original-code baseline exceeds its deadline. */
    private static final String BASELINE_DEADLINE =
            "The original-code run did not finish before its deadline; run it again";
    /** Reason retained when Sandbox is unavailable for an original-code baseline. */
    private static final String BASELINE_UNAVAILABLE =
            "The sandbox is not available; run the original code again later";

    private BugFixPreviewErrors() {
    }

    /**
     * Classifies current and historical results with a generic fallback.
     * @param status execution status
     * @param reason retained server-owned reason
     * @return stable error code, or null when no error occurred
     */
    public static PracticalErrorCode code(BugFixPreviewStatus status, String reason) {
        return switch (status) {
            case READY -> null;
            case PENDING -> PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_PENDING;
            case INVALID -> PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_INVALID;
            case FAILED -> failure(reason);
        };
    }

    private static PracticalErrorCode failure(String reason) {
        PracticalErrorCode stageCode = PreviewFailureStage.codeOf(reason);
        if (stageCode != null) {
            return stageCode;
        }
        if (reason != null && reason.startsWith(BaselineOutcome.COMPILATION_PREFIX)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED;
        }
        if (DraftPreviewVerdict.NO_PRIVATE_TEST.equals(reason)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_NO_PRIVATE_TESTS;
        }
        if (BaselineOutcome.NO_TEST.equals(reason)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_NO_TESTS;
        }
        if (BaselineOutcome.INCOMPLETE_RUN.equals(reason)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE;
        }
        if (DEADLINE.equals(reason) || BASELINE_DEADLINE.equals(reason)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT;
        }
        if (UNAVAILABLE.equals(reason) || BASELINE_UNAVAILABLE.equals(reason)) {
            return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_UNAVAILABLE;
        }
        return PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_FAILED;
    }
}
