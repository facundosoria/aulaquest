package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads one file of a commit from GitHub's raw file host, which does not
 * spend the REST API quota. Each path segment is encoded on its own, so a
 * file name can never change the address that is requested.
 */
@Component
public class GitHubRawClient {

    /** Logger; never receives file contents. */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubRawClient.class);

    /** Client pointed at the raw file host. */
    private final RestClient http;

    /**
     * @param githubRawRestClient client pointed at the raw file host
     */
    public GitHubRawClient(@Qualifier("githubRawRestClient") RestClient githubRawRestClient) {
        this.http = githubRawRestClient;
    }

    /**
     * @param owner owner of the repository
     * @param name name of the repository
     * @param commitSha commit the file belongs to
     * @param path path from the root of the repository
     * @return the bytes of the file
     */
    public byte[] file(String owner, String name, String commitSha, String path) {
        List<String> segments = new ArrayList<>(List.of(owner, name, commitSha));
        segments.addAll(Arrays.asList(path.split("/")));
        byte[] body;
        try {
            body = http.get()
                    .uri(builder -> builder.pathSegment(segments.toArray(String[]::new)).build())
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientResponseException rejected) {
            throw GitHubFailures.translate(rejected, Reason.NOT_FOUND);
        } catch (ResourceAccessException unreachable) {
            LOG.warn("GitHub raw files could not be reached: {}", unreachable.getClass().getSimpleName());
            throw new GitHubRepositoryException(Reason.UNAVAILABLE, null, unreachable);
        } catch (RestClientException failed) {
            LOG.warn("GitHub raw files answered an unexpected body");
            throw new GitHubRepositoryException(Reason.UNAVAILABLE, null, failed);
        }
        return body == null ? new byte[0] : body;
    }
}
