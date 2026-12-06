package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads repositories from the GitHub REST API. It is only called when a
 * teacher publishes a repository: three calls resolve it, pin its ref to a
 * commit and list that commit's whole tree. A private one needs the teacher's
 * token, sent on those calls only. No GitHub body or header leaves this class.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class GitHubRepositoryClient {

    /** Logger; never receives tokens or response bodies. */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubRepositoryClient.class);

    /** Parser of the JSON bodies. */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A full commit id. */
    private static final Pattern COMMIT_SHA = Pattern.compile("[0-9a-f]{40}");

    /** Path of a repository. */
    private static final String REPOSITORY_PATH = "/repos/{owner}/{name}";

    /** Field that tells a file ("blob") from a folder ("tree") or a submodule. */
    private static final String FIELD_TYPE = "type";

    /** Client pointed at the GitHub API, with the token when there is one. */
    private final RestClient http;

    /**
     * @param githubRestClient client pointed at the GitHub API
     */
    public GitHubRepositoryClient(@Qualifier("githubRestClient") RestClient githubRestClient) {
        this.http = githubRestClient;
    }

    /**
     * Looks up a public repository. A private one is reported as not found.
     *
     * @param owner owner as the teacher wrote it
     * @param name name as the teacher wrote it
     * @return the repository, with its names as GitHub spells them
     */
    public GitHubRepositoryInfo repository(String owner, String name) {
        return repository(owner, name, null);
    }

    /**
     * Looks up a repository. Without a token a private one is reported as not
     * found, since students could never open it.
     *
     * @param owner owner as the teacher wrote it
     * @param name name as the teacher wrote it
     * @param token the teacher's token, or {@code null}
     * @return the repository, with its names as GitHub spells them
     */
    public GitHubRepositoryInfo repository(String owner, String name, GitHubToken token) {
        Map<?, ?> body = asObject(get(Reason.NOT_FOUND, token, REPOSITORY_PATH, owner, name));
        boolean privateRepository = Boolean.TRUE.equals(body.get("private"));
        if (privateRepository && token == null) {
            throw new GitHubRepositoryException(Reason.NOT_FOUND);
        }
        Map<?, ?> ownerObject = asObject(body.get("owner"));
        return new GitHubRepositoryInfo(text(ownerObject, "login"), text(body, "name"),
                text(body, "default_branch"), optionalText(body, "description"), privateRepository);
    }

    /**
     * Resolves a branch, tag or commit to the commit it points to now. The ref
     * travels as a query value, so a branch with a slash needs no escaping.
     *
     * @param owner owner of the repository
     * @param name name of the repository
     * @param ref branch, tag or commit
     * @param token the teacher's token, or {@code null}
     * @return the full commit id
     */
    public String commitSha(String owner, String name, String ref, GitHubToken token) {
        Object body = get(Reason.REF_NOT_FOUND, token, REPOSITORY_PATH + "/commits?sha={ref}&per_page=1",
                owner, name, ref);
        if (!(body instanceof List<?> commits) || commits.isEmpty()) {
            throw new GitHubRepositoryException(Reason.REF_NOT_FOUND);
        }
        String sha = text(asObject(commits.get(0)), "sha");
        if (!COMMIT_SHA.matcher(sha).matches()) {
            throw invalidResponse(null);
        }
        return sha;
    }

    /**
     * Lists every file and folder of a commit in one call.
     *
     * @param owner owner of the repository
     * @param name name of the repository
     * @param commitSha commit to list
     * @param token the teacher's token, or {@code null}
     * @return the tree, without submodules
     */
    public GitHubTree tree(String owner, String name, String commitSha, GitHubToken token) {
        Map<?, ?> body = asObject(get(Reason.REF_NOT_FOUND, token,
                REPOSITORY_PATH + "/git/trees/{sha}?recursive=1", owner, name, commitSha));
        if (!(body.get("tree") instanceof List<?> raw)) {
            throw invalidResponse(null);
        }
        List<GitHubTree.Entry> entries = new ArrayList<>(raw.size());
        for (Object item : raw) {
            Map<?, ?> entry = asObject(item);
            String type = text(entry, FIELD_TYPE);
            // A submodule ("commit") points to another repository: it has no content here.
            if ("blob".equals(type) || "tree".equals(type)) {
                boolean directory = "tree".equals(type);
                Long size = directory || !(entry.get("size") instanceof Number number)
                        ? null : number.longValue();
                entries.add(new GitHubTree.Entry(text(entry, "path"), directory, size));
            }
        }
        return new GitHubTree(entries, Boolean.TRUE.equals(body.get("truncated")));
    }

    // notFound is what a 404 means for this call: a missing repository or a missing ref.
    // The teacher's token replaces, for this call only, the one of the service.
    private Object get(Reason notFound, GitHubToken token, String uri, Object... variables) {
        byte[] body;
        try {
            body = http.get().uri(uri, variables)
                    .headers(headers -> {
                        if (token != null) {
                            headers.setBearerAuth(token.value());
                        }
                    })
                    .retrieve().body(byte[].class);
        } catch (RestClientResponseException rejected) {
            throw GitHubFailures.translate(rejected, notFound, token != null);
        } catch (ResourceAccessException unreachable) {
            LOG.warn("GitHub could not be reached: {}", unreachable.getClass().getSimpleName());
            throw new GitHubRepositoryException(Reason.UNAVAILABLE, null, unreachable);
        } catch (RestClientException failed) {
            throw invalidResponse(failed);
        }
        if (body == null || body.length == 0) {
            throw invalidResponse(null);
        }
        try {
            return JSON.readValue(body, Object.class);
        } catch (IOException malformed) {
            throw invalidResponse(malformed);
        }
    }

    private static Map<?, ?> asObject(Object value) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw invalidResponse(null);
    }

    private static String text(Map<?, ?> body, String field) {
        if (body.get(field) instanceof String value && !value.isBlank()) {
            return value;
        }
        throw invalidResponse(null);
    }

    private static String optionalText(Map<?, ?> body, String field) {
        return body.get(field) instanceof String value && !value.isBlank() ? value : null;
    }

    private static GitHubRepositoryException invalidResponse(Throwable cause) {
        LOG.warn("GitHub answered an unexpected body");
        return new GitHubRepositoryException(Reason.UNAVAILABLE, null, cause);
    }
}
