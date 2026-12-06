package ar.edu.utn.frc.tup.p4.workspace.validation.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;

import java.util.List;
import java.util.Map;

/**
 * Reads the bytes of some files of one branch at its exact commit. The validator decides which files to ask for and
 * how many; the source only fetches them, and leaves out any file larger than the bound.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface BlobSource {

    /**
     * Reads the files.
     * @param tree the branch the entries belong to
     * @param entries the entries whose bytes are wanted
     * @param maxBytesPerBlob the largest file that may be read
     * @return the bytes of the files that were read, by path
     */
    Map<String, byte[]> read(TemplateTree tree, List<GitTreeEntry> entries, int maxBytesPerBlob);
}
