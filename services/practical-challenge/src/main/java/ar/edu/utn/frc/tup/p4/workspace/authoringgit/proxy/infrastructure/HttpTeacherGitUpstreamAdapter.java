package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamResponse;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/**
 * JDK HTTP client adapter for the teacher upstream. It streams the staged body
 * with its exact length, forwards only safe headers, and adds the server-side
 * credential itself. Redirects are never followed.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace", "PMD.CloseResource"})
public final class HttpTeacherGitUpstreamAdapter implements TeacherGitUpstreamPort {

    /** Header that carries the server-side credential. */
    private static final String AUTHORIZATION = "Authorization";

    /** Header that carries the response media type. */
    private static final String CONTENT_TYPE = "Content-Type";

    /** Upstream client. */
    private final HttpClient client;

    /** Teacher Git configuration with the request timeout. */
    private final TeacherGitProperties properties;

    /**
     * Creates the adapter.
     * @param gitProperties teacher Git configuration
     */
    public HttpTeacherGitUpstreamAdapter(TeacherGitProperties gitProperties) {
        this.properties = gitProperties;
        this.client = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public TeacherGitUpstreamResponse exchange(TeacherGitUpstreamRequest request) {
        try {
            return send(request);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new TeacherGitUpstreamException("The upstream Git provider could not be reached");
        } catch (IOException failure) {
            throw new TeacherGitUpstreamException("The upstream Git provider could not be reached");
        }
    }

    private TeacherGitUpstreamResponse send(TeacherGitUpstreamRequest request)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(request.url()))
                .timeout(properties.requestTimeout())
                .header(AUTHORIZATION, request.authorization());
        request.headers().forEach(builder::header);
        if (request.body() == null) {
            builder.method(request.method(), HttpRequest.BodyPublishers.noBody());
        } else {
            InputStream body = request.body();
            HttpRequest.BodyPublisher streamed = HttpRequest.BodyPublishers.ofInputStream(() -> body);
            HttpRequest.BodyPublisher publisher = request.bodyLength() >= 0
                    ? HttpRequest.BodyPublishers.fromPublisher(streamed, request.bodyLength())
                    : streamed;
            builder.method(request.method(), publisher);
        }
        HttpResponse<InputStream> response = client.send(builder.build(),
                HttpResponse.BodyHandlers.ofInputStream());
        return new TeacherGitUpstreamResponse(response.statusCode(),
                response.headers().firstValue(CONTENT_TYPE).orElse(null), response.body());
    }
}
