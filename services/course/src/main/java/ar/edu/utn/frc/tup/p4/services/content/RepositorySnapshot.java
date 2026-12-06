package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;

import java.util.List;

/**
 * A repository resolved against GitHub and ready to be saved.
 *
 * @param version the repository and the commit its ref was pinned to
 * @param entries the files and folders of that commit that will be kept
 */
public record RepositorySnapshot(RepositoryVersion version, List<GitHubTree.Entry> entries) {

    /**
     * Copies the list, so the snapshot cannot change after it is resolved.
     */
    public RepositorySnapshot {
        entries = List.copyOf(entries);
    }
}
