package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * Published after a template version finalized and committed. A listener may
 * certify a Git-authored main branch outside the finalization transaction.
 *
 * @param challengeId challenge id
 * @param mainSha resulting main commit, or null when main is absent
 * @param mainCertified whether the finishing caller already certified main
 * @param source origin of the write
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateVersionFinalizedEvent(String challengeId, String mainSha, boolean mainCertified,
        TemplateVersionSource source) {
}
