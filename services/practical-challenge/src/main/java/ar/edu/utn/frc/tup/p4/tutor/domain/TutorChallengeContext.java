package ar.edu.utn.frc.tup.p4.tutor.domain;

import java.util.List;

/**
 * What the tutor is told about the exercise: the statement and the language come from the platform, the code
 * from the learner's workspace after sanitizing. It is transient (never stored) and travels once to the LLM
 * Service so a hint fits the exercise instead of a generic one.
 *
 * @param statement challenge statement, or null
 * @param language programming language of the challenge, or null
 * @param files code of the learner, already sanitized
 */
@SuppressWarnings("PMD.CommentSize")
public record TutorChallengeContext(String statement, String language, List<CodeFile> files) {

    /** Most files the tutor receives. */
    public static final int MAX_FILES = 4;

    /** Longest content kept per file, in characters. */
    public static final int MAX_FILE_CHARS = 6000;

    /** Longest statement kept, in characters. */
    public static final int MAX_STATEMENT_CHARS = 6000;

    /**
     * One file of the learner's workspace.
     * @param path relative path
     * @param content text of the file
     */
    public record CodeFile(String path, String content) {
    }

    /**
     * Whether there is anything to send.
     * @return true when the context carries no statement, language or file
     */
    public boolean isEmpty() {
        return (statement == null || statement.isBlank()) && (language == null || language.isBlank())
                && (files == null || files.isEmpty());
    }
}
