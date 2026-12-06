package ar.edu.utn.frc.tup.p4.authoring.domain;

/**
 * Policy that decides which repository relative paths the LLM may propose for a
 * challenge workspace. The current policy allows every file under the
 * repository root except the Git metadata directory and its children.
 */
public enum RepositoryPathPolicy {

    /** Whole repository except {@code .git} and its children. */
    ALL_REPOSITORY_EXCEPT_GIT;

    /** Git metadata segment, never authored. */
    private static final String GIT_SEGMENT = ".git";

    /** Segment that points to the current directory. */
    private static final String CURRENT_SEGMENT = ".";

    /** Segment that points to the parent directory. */
    private static final String PARENT_SEGMENT = "..";

    /** Repository path separator. */
    private static final String SEPARATOR = "/";

    /** Backslash, never a normalized repository path separator. */
    private static final char BACKSLASH = '\\';

    /** Nul character, never part of a repository path. */
    private static final char NUL = '\0';

    /** Length of a Windows drive prefix, for example {@code C:}. */
    private static final int WINDOWS_DRIVE_PREFIX_LENGTH = 2;

    /** Index of the drive separator inside a Windows drive prefix. */
    private static final int WINDOWS_DRIVE_SEPARATOR_INDEX = 1;

    /** Separator that ends a Windows drive prefix. */
    private static final char WINDOWS_DRIVE_SEPARATOR = ':';

    /**
     * Tells whether a path is normalized, repository relative and allowed by
     * this policy: no absolute or drive prefix, no empty, current or parent
     * segment, no backslash, and no {@code .git} segment anywhere.
     * @param path the candidate repository relative path
     * @return {@code true} when the path may be used by an authoring operation
     */
    public boolean isAllowed(String path) {
        if (path == null || path.isEmpty() || path.endsWith(SEPARATOR) || path.indexOf(BACKSLASH) >= 0
                || path.indexOf(NUL) >= 0 || path.charAt(0) == '/') {
            return false;
        }
        if (path.length() >= WINDOWS_DRIVE_PREFIX_LENGTH
                && Character.isLetter(path.charAt(0))
                && path.charAt(WINDOWS_DRIVE_SEPARATOR_INDEX) == WINDOWS_DRIVE_SEPARATOR) {
            return false;
        }
        return normalized(path);
    }

    private static boolean normalized(String path) {
        for (String segment : path.split(SEPARATOR, -1)) {
            if (segment.isEmpty() || CURRENT_SEGMENT.equals(segment) || PARENT_SEGMENT.equals(segment)
                    || GIT_SEGMENT.equalsIgnoreCase(segment)) {
                return false;
            }
        }
        return true;
    }
}
