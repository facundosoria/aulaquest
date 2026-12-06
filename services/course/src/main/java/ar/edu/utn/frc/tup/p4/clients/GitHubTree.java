package ar.edu.utn.frc.tup.p4.clients;

import java.util.List;

/**
 * The file tree of one commit, as GitHub lists it in a single call.
 *
 * @param entries files and folders; submodules are left out
 * @param truncated whether GitHub cut the listing because it was too large
 */
public record GitHubTree(List<Entry> entries, boolean truncated) {

    /**
     * Copies the list, so the tree cannot change after it is read.
     */
    public GitHubTree {
        entries = List.copyOf(entries);
    }

    /**
     * One file or folder of the tree.
     *
     * @param path path from the root of the repository
     * @param directory whether it is a folder
     * @param size size in bytes of a file; {@code null} for a folder
     */
    public record Entry(String path, boolean directory, Long size) {
    }
}
