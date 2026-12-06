package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

/**
 * Reads the standard repository name a teacher clone uses as its local folder.
 *
 * <p>The preferred source is the persisted repository slug; the provider repository URL is only a
 * compatibility source for rows created before readable names existed.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.CommentSize")
public final class RepositoryFolderName {

    /** Git suffix stripped from a provider repository name. */
    private static final String GIT_SUFFIX = ".git";

    private RepositoryFolderName() {
    }

    /**
     * Extracts the repository name from a provider repository URL or {@code organization/name} value.
     * @param repositoryUrl the provider repository URL
     * @return the last path segment without {@code .git}, or {@code null} when it is absent
     */
    public static String fromRepositoryUrl(String repositoryUrl) {
        if (repositoryUrl == null) {
            return null;
        }
        String value = repositoryUrl.trim();
        int end = value.length();
        int query = value.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        int fragment = value.indexOf('#');
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        while (end > 0 && value.charAt(end - 1) == '/') {
            end--;
        }
        int slash = value.lastIndexOf('/', end - 1);
        String name = value.substring(slash + 1, end);
        if (name.endsWith(GIT_SUFFIX)) {
            name = name.substring(0, name.length() - GIT_SUFFIX.length());
        }
        return name.isBlank() ? null : name;
    }
}
