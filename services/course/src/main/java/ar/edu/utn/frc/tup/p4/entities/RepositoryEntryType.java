package ar.edu.utn.frc.tup.p4.entities;

/** Kind of entry in the saved file tree of a repository. */
public enum RepositoryEntryType {

    /** A file; it has a size. */
    FILE,

    /** A folder; its content are the entries whose parent path is its path. */
    DIRECTORY
}
