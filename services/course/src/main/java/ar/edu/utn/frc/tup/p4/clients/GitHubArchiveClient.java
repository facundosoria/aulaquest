package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import ar.edu.utn.frc.tup.p4.configs.GitHubArchiveProperties;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Downloads the zip of one commit of a private repository, with the teacher's
 * token. GitHub answers with a redirect to its archive host: that second call
 * goes only to a GitHub host and without the token. The archive is handed over
 * as a stream and cut off once it passes the configured size.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class GitHubArchiveClient {

    /** Host GitHub serves repository archives from. */
    static final String ARCHIVE_HOST = "codeload.github.com";

    /** Logger; never receives tokens or archive contents. */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubArchiveClient.class);

    /** Zip of a commit. */
    private static final String ZIPBALL_PATH = "/repos/{owner}/{name}/zipball/{sha}";

    /** Client pointed at the GitHub API, which never follows redirects. */
    private final RestClient http;

    /** Hosts a redirect may lead to. */
    private final Set<String> trustedHosts;

    /** Most bytes read from an archive. */
    private final long maxBytes;

    /**
     * @param githubArchiveRestClient client pointed at the GitHub API, without redirects
     * @param properties GitHub repository settings
     * @param archive download settings
     */
    public GitHubArchiveClient(@Qualifier("githubArchiveRestClient") RestClient githubArchiveRestClient,
                               GitHubRepositoryProperties properties, GitHubArchiveProperties archive) {
        this.http = githubArchiveRestClient;
        this.trustedHosts = Set.of(ARCHIVE_HOST, URI.create(properties.apiBaseUrl()).getHost());
        this.maxBytes = archive.maxBytes();
    }

    /**
     * Reads the zip of a commit. Every folder in it sits under one root folder
     * named after the repository and the commit.
     *
     * @param version owner, name and commit of the repository
     * @param token the teacher's token
     * @param reader what reads the zip while it arrives
     */
    public void read(ArchiveVersion version, GitHubToken token, ArchiveReader reader) {
        try {
            URI next = http.get().uri(ZIPBALL_PATH, version.owner(), version.name(), version.commitSha())
                    .headers(headers -> headers.setBearerAuth(token.value()))
                    .exchange((request, response) -> receive(response, true, reader), true);
            if (next != null) {
                http.get().uri(trusted(next))
                        .exchange((request, response) -> receive(response, false, reader), true);
            }
        } catch (ResourceAccessException unreachable) {
            LOG.warn("GitHub archive could not be read: {}", unreachable.getClass().getSimpleName());
            throw new GitHubRepositoryException(Reason.UNAVAILABLE, null, unreachable);
        } catch (RestClientException failed) {
            LOG.warn("GitHub archive answered an unexpected response");
            throw new GitHubRepositoryException(Reason.UNAVAILABLE, null, failed);
        }
    }

    // Returns where GitHub redirects to, or null once the zip was read.
    private URI receive(ClientHttpResponse response, boolean withToken, ArchiveReader reader) throws IOException {
        if (response.getStatusCode().isError()) {
            throw GitHubFailures.translate(new RestClientResponseException("GitHub archive failed",
                    response.getStatusCode(), response.getStatusText(), response.getHeaders(), null, null),
                    Reason.NOT_FOUND, withToken);
        }
        if (withToken && response.getStatusCode().is3xxRedirection()) {
            URI location = response.getHeaders().getLocation();
            if (location == null) {
                throw unexpected();
            }
            return location;
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw unexpected();
        }
        reader.read(new LimitedInputStream(response.getBody(), maxBytes));
        return null;
    }

    private URI trusted(URI location) {
        String host = location.getHost() == null ? "" : location.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equals(location.getScheme()) || !trustedHosts.contains(host)) {
            LOG.warn("GitHub redirected the archive to an unexpected host");
            throw unexpected();
        }
        return location;
    }

    private static GitHubRepositoryException unexpected() {
        return new GitHubRepositoryException(Reason.UNAVAILABLE);
    }

    /**
     * Owner, name and commit of the archive to read.
     *
     * @param owner owner of the repository
     * @param name name of the repository
     * @param commitSha commit to download
     */
    public record ArchiveVersion(String owner, String name, String commitSha) {
    }

    /** Reads a zip while it arrives. */
    @FunctionalInterface
    public interface ArchiveReader {

        /**
         * @param zip the archive; reading past the limit fails with TOO_LARGE
         * @throws IOException when the zip cannot be read
         */
        void read(InputStream zip) throws IOException;
    }

    /** Fails with TOO_LARGE as soon as more than the limit was read. */
    private static final class LimitedInputStream extends FilterInputStream {

        /** Bytes still allowed. */
        private long left;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            this.left = limit;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                count(read);
            }
            return read;
        }

        private void count(long read) {
            left -= read;
            if (left < 0) {
                throw new GitHubRepositoryException(Reason.TOO_LARGE);
            }
        }
    }
}
