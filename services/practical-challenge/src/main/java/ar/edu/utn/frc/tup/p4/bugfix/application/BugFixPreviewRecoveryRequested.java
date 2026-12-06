package ar.edu.utn.frc.tup.p4.bugfix.application;

/**
 * Requests one read of a dispatched preview whose completion notice may be lost.
 * @param previewId persisted preview identifier
 * @param executionId persisted Sandbox execution identifier
 */
public record BugFixPreviewRecoveryRequested(String previewId, String executionId) { }
