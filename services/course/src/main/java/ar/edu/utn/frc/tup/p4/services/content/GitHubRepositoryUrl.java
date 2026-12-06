package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import org.springframework.http.HttpStatus;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A github.com/{owner}/{repo}[/tree/{ref}] URL, reduced to checked parts; the
 * teacher's URL itself is never requested.
 * @param owner owner as the teacher wrote it
 * @param name name as the teacher wrote it
 * @param ref branch, tag or commit, or {@code null} for the default branch
 */
public record GitHubRepositoryUrl(String owner, String name, String ref) {

    /** Hosts that serve GitHub repositories. */
    private static final Set<String> HOSTS = Set.of("github.com", "www.github.com");

    /** A GitHub user or organization name. */
    private static final Pattern OWNER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,38}");

    /** A GitHub repository name. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]{1,100}");

    /** A branch, tag or commit; a branch may hold slashes. */
    private static final Pattern REF = Pattern.compile("[A-Za-z0-9._/-]{1,255}");

    /** Path segment that introduces a ref in a repository URL. */
    private static final String TREE = "tree";

    /** Suffix a clone URL carries. */
    private static final String GIT_SUFFIX = ".git";

    /** Segments of "/owner/repo"; the first one is empty. */
    private static final int REPOSITORY_SEGMENTS = 3;

    /** Segment where the ref starts, right after "tree". */
    private static final int REF_SEGMENT = 4;

    /**
     * @param raw URL as the teacher sent it
     * @return the repository it names
     * @throws CourseException 400 COURSE_REPOSITORY_URL_INVALID for any other URL
     */
    public static GitHubRepositoryUrl parse(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().length() > CourseContent.MAX_URL_LENGTH) {
            throw invalid();
        }
        URI uri = toUri(raw.trim());
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !"http".equals(scheme) || !HOSTS.contains(host)
                || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getRawQuery() != null) {
            throw invalid();
        }
        return fromPath(uri.getPath() == null ? "" : uri.getPath());
    }

    // "/owner/repo", "/owner/repo.git" or "/owner/repo/tree/some/branch".
    private static GitHubRepositoryUrl fromPath(String path) {
        String trimmed = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        String[] segments = trimmed.split("/", -1);
        if (segments.length < REPOSITORY_SEGMENTS || !segments[0].isEmpty()) {
            throw invalid();
        }
        String owner = segments[1];
        String name = segments[2];
        String ref = null;
        if (segments.length == REPOSITORY_SEGMENTS && name.endsWith(GIT_SUFFIX)) {
            name = name.substring(0, name.length() - GIT_SUFFIX.length());
        } else if (segments.length > REPOSITORY_SEGMENTS) {
            if (segments.length <= REF_SEGMENT || !TREE.equals(segments[REPOSITORY_SEGMENTS])) {
                throw invalid();
            }
            ref = String.join("/", Arrays.copyOfRange(segments, REF_SEGMENT, segments.length));
        }
        if (!OWNER.matcher(owner).matches() || !NAME.matcher(name).matches()
                || ".".equals(name) || "..".equals(name) || ref != null && !validRef(ref)) {
            throw invalid();
        }
        return new GitHubRepositoryUrl(owner, name, ref);
    }

    private static boolean validRef(String ref) {
        return REF.matcher(ref).matches() && !ref.contains("..") && !ref.contains("//")
                && !ref.startsWith("/");
    }

    private static URI toUri(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw invalid(e);
        }
    }

    private static CourseException invalid() {
        return invalid(null);
    }

    private static CourseException invalid(URISyntaxException cause) {
        return new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_REPOSITORY_URL_INVALID,
                Map.of(), "The URL must be a GitHub repository: https://github.com/{owner}/{repo}"
                        + " or https://github.com/{owner}/{repo}/tree/{ref}.", cause);
    }
}
