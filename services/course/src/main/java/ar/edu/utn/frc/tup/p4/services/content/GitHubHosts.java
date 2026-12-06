package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Identifies addresses that must be published as GitHub repositories. */
public final class GitHubHosts {

    private GitHubHosts() {
    }

    /**
     * Tells whether the address names a repository root or one of its refs.
     *
     * @param rawUrl URL as the teacher sent it
     * @return true when it can be published as a GITHUB_REPO
     */
    public static boolean isRepository(String rawUrl) {
        if (!isGitHub(rawUrl)) {
            return false;
        }
        try {
            GitHubRepositoryUrl.parse(rawUrl);
            return true;
        } catch (CourseException invalid) {
            return false;
        }
    }

    /**
     * @param rawUrl URL as the teacher sent it
     * @return true when the host is github.com or www.github.com
     */
    public static boolean isGitHub(String rawUrl) {
        if (rawUrl == null) {
            return false;
        }
        try {
            String host = new URI(rawUrl.trim()).getHost();
            if (host == null) {
                return false;
            }
            String lowerCaseHost = host.toLowerCase(Locale.ROOT);
            return "github.com".equals(lowerCaseHost) || "www.github.com".equals(lowerCaseHost);
        } catch (URISyntaxException ignored) {
            return false;
        }
    }
}
