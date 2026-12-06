package ar.edu.utn.frc.tup.p4.challenges.model;

import java.util.UUID;

/**
 * What Practical froze for a publication: the refs, ledger version and hashes the content was
 * confirmed against. The academic digest alone cannot detect that any of them moved.
 * @param mainSha Practical {@code main} commit
 * @param testsSha Practical {@code tests} commit, the zero sha when the branch is absent
 * @param ledgerVersionId finalized ledger version the refs belong to
 * @param compositionSha256 raw hash of the composition document
 * @param evaluationSha256 hash of the private evaluation, the grading source
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalIdentity(String mainSha, String testsSha, UUID ledgerVersionId,
        String compositionSha256, String evaluationSha256) {

    /** Tells whether every part of the identity is present.
     * @return false when any part is missing or blank
     */
    public boolean complete() {
        return present(mainSha) && present(testsSha) && ledgerVersionId != null
                && present(compositionSha256) && present(evaluationSha256);
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
