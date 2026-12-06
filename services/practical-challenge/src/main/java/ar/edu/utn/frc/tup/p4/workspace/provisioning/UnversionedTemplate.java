package ar.edu.utn.frc.tup.p4.workspace.provisioning;

/**
 * A provisioned challenge whose template ledger has no accepted or partial version yet.
 * @param challengeId the challenge
 * @param mainSha the commit of its public template branch
 * @param testsSha the commit of its private tests branch, or null when it has none
 */
@SuppressWarnings("PMD.CommentSize")
public record UnversionedTemplate(String challengeId, String mainSha, String testsSha) {
}
