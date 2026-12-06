package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;

import java.util.List;

/**
 * One folder of a saved repository tree.
 *
 * @param path folder listed; empty for the root
 * @param readmePath README of the folder, or {@code null}
 * @param version the published version the tree belongs to
 * @param entries what the folder holds: folders first, then files, by name
 */
public record RepositoryFolder(String path, String readmePath, RepositoryVersion version,
                               List<CourseContentRepositoryEntry> entries) {

    /**
     * Copies the list, so the folder cannot change after it is read.
     */
    public RepositoryFolder {
        entries = List.copyOf(entries);
    }
}
