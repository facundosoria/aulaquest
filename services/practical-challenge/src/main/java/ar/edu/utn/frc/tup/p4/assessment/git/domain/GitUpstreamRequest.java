package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.io.InputStream;
import java.util.Map;

/**
 * A streaming request the proxy sends upstream (GIT-001, GIT-022). The body is an
 * {@link InputStream} that is relayed chunk by chunk, so a pack is never buffered;
 * the authorization header is server-side only and is excluded from the text form.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class GitUpstreamRequest {

    /** HTTP method of the request. */
    private final String method;

    /** Full upstream URL, never returned to the client. */
    private final String url;

    /** Safe headers to forward, such as Accept and Content-Type. */
    private final Map<String, String> headers;

    /** Body to relay, or null for a request without a body. */
    private final InputStream body;

    /** Declared length of the body, or a negative value when unknown. */
    private final long bodyLength;

    /** Server-side Authorization header value. */
    private final String authorization;

    /**
     * Creates the request.
     * @param httpMethod the HTTP method
     * @param targetUrl the upstream URL
     * @param safeHeaders the safe headers to forward
     * @param content the streaming body, may be null
     * @param declaredLength the declared body length, negative when unknown
     * @param credential the server-side Authorization header value
     */
    public GitUpstreamRequest(String httpMethod, String targetUrl, Map<String, String> safeHeaders,
            InputStream content, long declaredLength, String credential) {
        this.method = httpMethod;
        this.url = targetUrl;
        this.headers = Map.copyOf(safeHeaders);
        this.body = content;
        this.bodyLength = declaredLength;
        this.authorization = credential;
    }

    /**
     * Gives the HTTP method.
     * @return the method
     */
    public String method() {
        return method;
    }

    /**
     * Gives the upstream URL.
     * @return the URL
     */
    public String url() {
        return url;
    }

    /**
     * Gives the safe headers to forward.
     * @return the headers
     */
    public Map<String, String> headers() {
        return headers;
    }

    /**
     * Gives the streaming body.
     * @return the body, or null
     */
    public InputStream body() {
        return body;
    }

    /**
     * Gives the declared body length.
     * @return the length, negative when unknown
     */
    public long bodyLength() {
        return bodyLength;
    }

    /**
     * Gives the server-side Authorization header value.
     * @return the credential header, never log it
     */
    public String authorization() {
        return authorization;
    }

    /**
     * Masked text form, safe for logs and exceptions.
     * @return a form without the URL or the credential
     */
    @Override
    public String toString() {
        return "GitUpstreamRequest[" + method + " redacted]";
    }
}
