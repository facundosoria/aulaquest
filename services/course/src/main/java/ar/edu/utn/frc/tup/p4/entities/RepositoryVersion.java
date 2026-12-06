package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * @param owner owner of the repository, as GitHub spells it
 * @param name name of the repository, as GitHub spells it
 * @param ref branch, tag or commit the teacher chose, or the default branch
 * @param commitSha commit the ref pointed to when it was published
 * @param description description on GitHub; may be null
 * @param treeTruncated whether only part of the file tree was saved
 * @param privateRepository whether its files are only in the storage
 */
// The published version of a GITHUB_REPO; null for any other kind.
@Embeddable
@SuppressWarnings("PMD.CommentSize")
public record RepositoryVersion(
        @Column(name = "repository_owner", length = OWNER_LENGTH) String owner,
        @Column(name = "repository_name", length = NAME_LENGTH) String name,
        @Column(name = "repository_ref", length = REF_LENGTH) String ref,
        @Column(name = "repository_commit_sha", length = SHA_LENGTH) String commitSha,
        @Column(name = "repository_description", length = MAX_DESCRIPTION_LENGTH) String description,
        @Column(name = "repository_tree_truncated") Boolean treeTruncated,
        @Column(name = "repository_private") Boolean privateRepository) {

    /** Longest GitHub user or organization name. */
    public static final int OWNER_LENGTH = 39;

    /** Longest GitHub repository name. */
    public static final int NAME_LENGTH = 100;

    /** Longest branch or tag kept. */
    public static final int REF_LENGTH = 255;

    /** Length of a full commit id. */
    public static final int SHA_LENGTH = 40;

    /** Longest description kept, the width of its column. */
    public static final int MAX_DESCRIPTION_LENGTH = 350;

    /**
     * A version of a public repository.
     *
     * @param repoOwner owner of the repository, as GitHub spells it
     * @param repoName name of the repository, as GitHub spells it
     * @param pinnedRef branch, tag or commit the teacher chose, or the default branch
     * @param pinnedSha commit the ref pointed to when it was published
     * @param repoDescription description on GitHub; may be null
     * @param truncated whether only part of the file tree was saved
     */
    public RepositoryVersion(String repoOwner, String repoName, String pinnedRef, String pinnedSha,
                             String repoDescription, Boolean truncated) {
        this(repoOwner, repoName, pinnedRef, pinnedSha, repoDescription, truncated, Boolean.FALSE);
    }

    /**
     * @return true when GitHub only gives its files with the teacher's token
     */
    public boolean isPrivate() {
        return Boolean.TRUE.equals(privateRepository);
    }

    /**
     * @return the address of the pinned commit on GitHub
     */
    public String permalink() {
        return "https://github.com/" + owner + "/" + name + "/tree/" + commitSha;
    }
}
