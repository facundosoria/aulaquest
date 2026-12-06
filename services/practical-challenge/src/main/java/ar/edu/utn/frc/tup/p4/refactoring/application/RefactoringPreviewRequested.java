package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Published when a preview was requested, so it starts once the request is
 * committed.
 *
 * @param previewId the preview
 */
public record RefactoringPreviewRequested(String previewId) {
}
