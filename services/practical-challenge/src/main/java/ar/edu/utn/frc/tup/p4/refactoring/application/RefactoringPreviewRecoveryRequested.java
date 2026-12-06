package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Published when a preview execution may have lost its completion notice.
 *
 * @param previewId the preview
 * @param executionId the sandbox execution to read again
 */
public record RefactoringPreviewRecoveryRequested(String previewId, String executionId) {
}
