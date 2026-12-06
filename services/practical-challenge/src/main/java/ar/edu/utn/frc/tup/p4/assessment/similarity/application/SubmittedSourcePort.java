package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;

import java.util.List;
import java.util.Optional;

/**
 * Reads the text of a frozen submission and of the starter it was built from. The commit is the frozen one,
 * so what is read cannot change; the port runs with system privileges and is never an HTTP operation.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SubmittedSourcePort {

    /**
     * The text of one attempt.
     *
     * @param files the files of the frozen commit under the editor root
     * @param starter the files of the starter the attempt began from
     */
    record Sources(List<SourceText> files, List<SourceText> starter) {

        /** Copies the lists, so the value stays immutable. */
        public Sources {
            files = List.copyOf(files);
            starter = List.copyOf(starter);
        }
    }

    /**
     * Reads the files of an attempt's frozen commit and its starter.
     * @param attemptId the attempt
     * @param organizationId the organization of the attempt, so another organization never matches
     * @return the sources, empty when the attempt has no frozen commit or the content cannot be read
     */
    Optional<Sources> read(String attemptId, java.util.UUID organizationId);
}
