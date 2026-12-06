package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * One file-like entry of the tree of an exact commit, as the provider lists it. Directories are not listed.
 *
 * @param path the repository relative path of the entry
 * @param mode the Git file mode, for example {@code 100644}, {@code 120000} (symlink) or {@code 160000} (submodule)
 * @param type the Git object type: {@code blob} or {@code commit} (a submodule)
 * @param sizeBytes the size of the blob in bytes, null when the provider does not tell or for a submodule
 * @param blobSha the object id of the entry
 */
@SuppressWarnings("PMD.CommentSize")
public record GitTreeEntry(String path, String mode, String type, Long sizeBytes, String blobSha) {

    /** Mode of a symbolic link. */
    public static final String MODE_SYMLINK = "120000";

    /** Mode of a submodule (gitlink). */
    public static final String MODE_SUBMODULE = "160000";

    /** Object type of a regular blob. */
    public static final String TYPE_BLOB = "blob";

    /**
     * Tells whether the entry is a symbolic link.
     * @return true for mode 120000
     */
    public boolean isSymlink() {
        return MODE_SYMLINK.equals(mode);
    }

    /**
     * Tells whether the entry is a submodule.
     * @return true for mode 160000
     */
    public boolean isSubmodule() {
        return MODE_SUBMODULE.equals(mode);
    }

    /**
     * Tells whether the entry is a regular file whose content may be read.
     * @return true for a blob that is neither a symlink nor a submodule
     */
    public boolean isRegularFile() {
        return TYPE_BLOB.equals(type) && !isSymlink() && !isSubmodule();
    }
}
