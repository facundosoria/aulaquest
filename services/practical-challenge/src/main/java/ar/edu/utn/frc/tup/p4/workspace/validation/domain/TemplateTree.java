package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;

import java.util.List;

/**
 * The inventory of one branch of the template at an exact commit.
 *
 * @param branch the branch the commit belongs to: {@code main} or {@code tests}
 * @param commitSha the exact commit, null when the branch does not exist
 * @param entries the file-like entries of its tree, without directories
 */
@SuppressWarnings("PMD.UnusedAssignment")
public record TemplateTree(String branch, String commitSha, List<GitTreeEntry> entries) {

    /** Name of the public branch. */
    public static final String MAIN = "main";

    /** Name of the private branch. */
    public static final String TESTS = "tests";

    /**
     * Copies the entries so the tree stays immutable.
     * @param branch the branch name
     * @param commitSha the exact commit, null when the branch does not exist
     * @param entries the entries
     */
    public TemplateTree {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    /**
     * Builds the tree of a branch that does not exist.
     * @param branch the branch name
     * @return an empty tree without commit
     */
    public static TemplateTree absent(String branch) {
        return new TemplateTree(branch, null, List.of());
    }

    /**
     * Tells whether the branch exists at some commit.
     * @return true when there is a commit
     */
    public boolean exists() {
        return commitSha != null;
    }
}
