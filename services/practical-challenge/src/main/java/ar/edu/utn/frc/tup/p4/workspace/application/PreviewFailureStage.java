package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import java.util.Arrays;

/** Safe persisted reasons shared by both repository preview runners. */
public enum PreviewFailureStage {
    /** Resolving the authorized cohort Git configuration. */
    GIT_CONFIGURATION("The preview Git configuration could not be resolved",
            PracticalErrorCode.PRACTICAL_PREVIEW_GIT_CONFIGURATION_FAILED),
    /** Creating private immutable Git commits. */
    SNAPSHOT_CREATION("The preview snapshot could not be created in Git",
            PracticalErrorCode.PRACTICAL_PREVIEW_SNAPSHOT_CREATION_FAILED),
    /** Registering the snapshot before handing it to Sandbox. */
    SNAPSHOT_PERSISTENCE("The preview snapshot could not be registered",
            PracticalErrorCode.PRACTICAL_PREVIEW_SNAPSHOT_PERSISTENCE_FAILED),
    /** Sending the registered snapshot to Sandbox. */
    SANDBOX_DISPATCH("The preview execution could not be sent to Sandbox",
            PracticalErrorCode.PRACTICAL_PREVIEW_SANDBOX_DISPATCH_FAILED);

    /** Safe reason of a draft that reached a runner unable to execute it. */
    public static final String LOCAL_DRAFT_UNSUPPORTED_REASON =
            "Local mode cannot run complete drafts; use an environment connected to Sandbox";

    /** Safe reason persisted instead of exception messages. */
    private final String safeText;
    /** Stable wire diagnostic. */
    private final PracticalErrorCode code;

    PreviewFailureStage(String safeReason, PracticalErrorCode errorCode) {
        this.safeText = safeReason;
        this.code = errorCode;
    }

    /** Returns the safe persisted reason.
     * @return reason without provider diagnostics
     */
    public String reason() {
        return safeText;
    }

    /** Resolves a known persisted reason without interpreting historical diagnostics.
     * @param retainedReason retained reason, possibly null
     * @return stable code, or null for another failure
     */
    public static PracticalErrorCode codeOf(String retainedReason) {
        if (LOCAL_DRAFT_UNSUPPORTED_REASON.equals(retainedReason)) {
            return PracticalErrorCode.PRACTICAL_PREVIEW_LOCAL_DRAFT_UNSUPPORTED;
        }
        return Arrays.stream(values()).filter(stage -> stage.safeText.equals(retainedReason))
                .map(stage -> stage.code).findFirst().orElse(null);
    }

    /**
     * Refines the stage a failure happened in.
     * @param stage stage that was running
     * @param failure what went wrong
     * @return the Git configuration stage if it was missing, else the stage
     */
    public static PreviewFailureStage refine(PreviewFailureStage stage, RuntimeException failure) {
        boolean unconfigured = failure instanceof ar.edu.utn.frc.tup.p4.workspace.domain.exception
                .WorkspaceNotConfiguredException;
        return stage == SNAPSHOT_CREATION && unconfigured ? GIT_CONFIGURATION : stage;
    }
}
