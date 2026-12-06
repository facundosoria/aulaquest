package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamResponse;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * Streaming adapter of the upstream Git provider (GIT-001, GIT-022). It relays the
 * Smart HTTP request body and the response body chunk by chunk with the JDK HTTP
 * client, so a pack never sits in memory whole. The Authorization header is added
 * here and never travels to the client, and the response of an error is discarded
 * untouched so nothing from upstream reaches the student (GIT-003).
 */
@Component
@SuppressWarnings({"PMD.PreserveStackTrace", "PMD.CloseResource"})
public class HttpGitUpstreamAdapter implements GitUpstreamPort {

    /** Header the credential travels in, upstream only. */
    private static final String AUTHORIZATION = "Authorization";

    /** Header that carries the response media type. */
    private static final String CONTENT_TYPE = "Content-Type";

    /** The upstream client. */
    private final HttpClient client;

    /** Configured timeouts, limits and observation size. */
    private final AssessmentGitProperties properties;

    /**
     * Creates the adapter.
     * @param gitProperties the proxy configuration
     */
    public HttpGitUpstreamAdapter(AssessmentGitProperties gitProperties) {
        this.properties = gitProperties;
        this.client = HttpClient.newBuilder()
                .connectTimeout(gitProperties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GitUpstreamResponse exchange(GitUpstreamRequest request) {
        try {
            return send(request);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new GitProxyException(GitProxyFailure.UPSTREAM_ERROR,
                    "The upstream Git provider could not be reached");
        } catch (IOException failure) {
            if (isPackTooLarge(failure)) {
                throw new GitProxyException(GitProxyFailure.PACK_TOO_LARGE,
                        "The pack exceeds the configured maximum");
            }
            throw new GitProxyException(GitProxyFailure.UPSTREAM_ERROR,
                    "The upstream Git provider could not be reached");
        }
    }

    private GitUpstreamResponse send(GitUpstreamRequest request) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(request.url()))
                .timeout(properties.requestTimeout())
                .header(AUTHORIZATION, request.authorization());
        request.headers().forEach(builder::header);
        PrefixCapturingInputStream capture = null;
        if (request.body() == null) {
            builder.method(request.method(), HttpRequest.BodyPublishers.noBody());
        } else {
            capture = new PrefixCapturingInputStream(request.body(), properties.observationBytes());
            InputStream bounded = new BoundedInputStream(capture, properties.maxPackBytes());
            HttpRequest.BodyPublisher streamed = HttpRequest.BodyPublishers.ofInputStream(() -> bounded);
            HttpRequest.BodyPublisher publisher = request.bodyLength() >= 0
                    ? HttpRequest.BodyPublishers.fromPublisher(streamed, request.bodyLength())
                    : streamed;
            builder.method(request.method(), publisher);
        }
        HttpResponse<InputStream> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofInputStream());
        byte[] prefix = capture == null ? new byte[0] : capture.captured();
        long requestBytes = capture == null ? 0 : capture.observedBytes();
        return new GitUpstreamResponse(response.statusCode(),
                response.headers().firstValue(CONTENT_TYPE).orElse(null), response.body(), prefix, requestBytes);
    }

    private static boolean isPackTooLarge(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof BoundedInputStream.PackTooLargeException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
