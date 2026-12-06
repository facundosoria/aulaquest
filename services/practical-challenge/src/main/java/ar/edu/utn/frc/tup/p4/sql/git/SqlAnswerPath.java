package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKeyParser;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Policy of the repository path where the student writes the SQL answer. The path is fixed by the version of the
 * challenge (the {@code source} of its answer key) and defaults to {@link #DEFAULT_SOURCE} when the key names none:
 * every SQL exercise is solved in the desktop app.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SqlAnswerPath {

    /**
     * Extension every SQL answer file has.
     */
    public static final String EXTENSION = ".sql";

    /**
     * Answer file of an SQL exercise whose key names none.
     */
    public static final String DEFAULT_SOURCE = "solution.sql";

    /**
     * Longest path accepted.
     */
    static final int MAX_LENGTH = 120;

    /**
     * Deepest directory nesting accepted.
     */
    static final int MAX_SEGMENTS = 5;

    /**
     * Characters a segment may have: nothing that Windows, shells or Git treat in a special way.
     */
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    /**
     * Names that Windows reserves, with or without extension.
     */
    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul", "com1", "com2", "com3", "com4",
            "com5", "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8",
            "lpt9");

    /**
     * Top-level folders that are never part of the public projection the student receives.
     */
    private static final Set<String> NOT_PUBLIC = Set.of("tests", ".git", ".github");

    /**
     * Folder name the repository projection leaves out wherever it appears in a path, not only at the top. The
     * provider adapter excludes a file when any segment equals it, ignoring case.
     */
    private static final String TESTS_FOLDER = "tests";

    /**
     * Path of the starter text of the SQL editor. A key that names no answer file gets it as its source, so it is
     * never the answer file: the answer lives at {@link #DEFAULT_SOURCE} in that case.
     */
    private static final String STARTER_PATH = SqlKeyParser.STARTER_PATH;

    private SqlAnswerPath() {
    }

    /**
     * Tells whether the answer key names a source of its own. A key without {@code source} gets the Java default,
     * and that is not a declaration. The starter path of the editor is not a declaration either, because versions
     * written before this rule store it for a key that named nothing.
     * @param key the answer key
     * @return true when the key declares a source other than the default
     */
    public static boolean isDeclared(AnswerKey key) {
        return key.source() != null && !AnswerKey.DEFAULT_SOURCE.equals(key.source())
                && !STARTER_PATH.equals(key.source());
    }

    /**
     * The repository path of the answer of an exercise: the one the key declares, or
     * {@link #DEFAULT_SOURCE} when it names none, so every SQL exercise is answered in the desktop app.
     * @param key the answer key
     * @return the path the answer lives at
     * @throws InvalidSqlAnswerPathException when a declared path breaks a rule
     */
    public static String of(AnswerKey key) {
        return isDeclared(key) ? require(key.source()) : DEFAULT_SOURCE;
    }

    /**
     * Validates a path.
     * @param path the path from the answer key
     * @return the same path once it passed every rule
     * @throws InvalidSqlAnswerPathException when the path breaks a rule
     */
    public static String require(String path) {
        if (path == null || path.isBlank()) {
            throw new InvalidSqlAnswerPathException("The answer path is empty");
        }
        if (path.length() > MAX_LENGTH) {
            throw new InvalidSqlAnswerPathException("The answer path is longer than " + MAX_LENGTH + " characters");
        }
        String[] segments = path.split("/", -1);
        if (segments.length > MAX_SEGMENTS) {
            throw new InvalidSqlAnswerPathException("The answer path has more than " + MAX_SEGMENTS + " levels");
        }
        for (String segment : segments) {
            requireSegment(segment);
        }
        if (NOT_PUBLIC.contains(segments[0].toLowerCase(Locale.ROOT)) || inTestsFolder(segments)) {
            throw new InvalidSqlAnswerPathException("The answer path is outside the public projection");
        }
        if (!path.endsWith(EXTENSION)) {
            throw new InvalidSqlAnswerPathException("The answer path must end with " + EXTENSION);
        }
        return path;
    }

    // The projection read at submission drops the file if ANY folder is named tests, not only the first.
    private static boolean inTestsFolder(String... segments) {
        for (int index = 0; index < segments.length - 1; index++) {
            if (TESTS_FOLDER.equalsIgnoreCase(segments[index])) {
                return true;
            }
        }
        return false;
    }

    private static void requireSegment(String segment) {
        if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
            throw new InvalidSqlAnswerPathException("The answer path must be relative and normalized");
        }
        if (!SEGMENT.matcher(segment).matches() || segment.endsWith(".")) {
            throw new InvalidSqlAnswerPathException("The answer path has a segment with characters that are not allowed");
        }
        String base = segment.contains(".") ? segment.substring(0, segment.indexOf('.')) : segment;
        if (RESERVED.contains(base.toLowerCase(Locale.ROOT))) {
            throw new InvalidSqlAnswerPathException("The answer path uses a reserved name");
        }
    }
}
