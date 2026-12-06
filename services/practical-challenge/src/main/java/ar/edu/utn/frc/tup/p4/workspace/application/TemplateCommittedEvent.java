package ar.edu.utn.frc.tup.p4.workspace.application;

/**
 * Published when the professor saved the template of a challenge, so other
 * modules can react to its new commits once the save is committed.
 *
 * @param challengeId the challenge whose template was saved
 */
public record TemplateCommittedEvent(String challengeId) {
}
