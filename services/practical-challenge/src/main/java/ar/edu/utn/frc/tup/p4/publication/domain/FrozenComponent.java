package ar.edu.utn.frc.tup.p4.publication.domain;

/**
 * A component as it was frozen. Template provenance is present only when a verified pin existed.
 * @param id component id
 * @param technologyId catalog technology
 * @param runtimeRef approved runtime the composition names
 * @param runtimeDigest verified runtime digest, always present on a frozen component
 * @param function {@code BACKEND} or {@code FRONTEND}
 * @param root repository folder of the component
 * @param templateRepository template repository, null when none was verified
 * @param templateCommitSha full template commit, null when none was verified
 */
@SuppressWarnings("PMD.CommentSize")
public record FrozenComponent(String id, String technologyId, String runtimeRef, String runtimeDigest,
        String function, String root, String templateRepository, String templateCommitSha) {
}
