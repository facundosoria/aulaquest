package ar.edu.utn.frc.tup.p4.instructortests;

import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;

/**
 * Port that supplies the instructor's test files for a practical
 * challenge. The local evaluator consumes Java test sources, while a
 * Sandbox-aware implementation may supply the complete tests-path wrapper.
 */
@SuppressWarnings("PMD.CommentSize")
public interface InstructorTestFilesProvider {

    /**
     * Fetches Java test sources for the local evaluator.
     * @param practicalChallengeId the id of the practical challenge
     * @return the instructor's test files
     */
    List<FileContent> fetchTestFiles(String practicalChallengeId);

    /**
     * Fetches Java tests from an immutable evaluation snapshot.
     * @param challengeId challenge identifier
     * @param templateSha pinned template commit
     * @param testsSha pinned tests commit
     * @return runnable Java tests
     */
    default List<FileContent> fetchPinnedTestFiles(String challengeId, String templateSha, String testsSha) {
        throw new UnsupportedOperationException("This test provider cannot read immutable test snapshots");
    }

    /**
     * Fetches the pinned tests of a language, using its project layout.
     * @param challengeId challenge identifier
     * @param templateSha pinned template commit
     * @param testsSha pinned tests commit
     * @param language challenge language
     * @param layout challenge language layout
     * @return runnable instructor files
     */
    default List<FileContent> fetchPinnedTestFiles(String challengeId, String templateSha, String testsSha,
            ProgrammingLanguage language, ProjectLayout layout) {
        return fetchPinnedTestFiles(challengeId, templateSha, testsSha);
    }

    /**
     * Fetches local tests for a language while retaining legacy Java adapters.
     * @param practicalChallengeId challenge identifier
     * @param language challenge language
     * @return runnable instructor files
     */
    default List<FileContent> fetchLocalTestFiles(String practicalChallengeId, ProgrammingLanguage language) {
        return fetchTestFiles(practicalChallengeId);
    }

    /**
     * Fetches the complete test wrapper for Sandbox execution.
     * @param practicalChallengeId the id of the practical challenge
     * @return test files, including wrapper configuration when provided
     */
    default List<FileContent> fetchSandboxTestFiles(String practicalChallengeId) {
        return fetchTestFiles(practicalChallengeId);
    }
}
