package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.io.InputStream;

/**
 * An answer from the upstream Git provider (GIT-022). Ordinary response bodies are
 * streamed untouched; receive-pack report-status is bounded and inspected before it
 * is returned to the client.
 *
 * <p>The captured request prefix is the bounded first bytes of the push body, read
 * for information only to record the ref updates.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public final class GitUpstreamResponse {

    /** HTTP status answered by the upstream. */
    private final int status;

    /** Content type of the body, may be null. */
    private final String contentType;

    /** Streaming body of the answer. */
    private final InputStream body;

    /** Bounded prefix of the request body, empty for a request without one. */
    private final byte[] requestPrefix;

    /** Actual request body bytes consumed by the upstream transport. */
    private final long requestBytes;

    /**
     * Creates the response.
     * @param statusCode the upstream status
     * @param mediaType the content type, may be null
     * @param stream the streaming body
     * @param prefix the captured request prefix, never null
     */
    public GitUpstreamResponse(int statusCode, String mediaType, InputStream stream, byte[] prefix) {
        this(statusCode, mediaType, stream, prefix, prefix.length);
    }

    /**
     * Creates the response including the actual request byte count.
     * @param statusCode the upstream status
     * @param mediaType the content type, may be null
     * @param stream the response body
     * @param prefix bounded captured request prefix
     * @param consumedRequestBytes actual request bytes consumed by the transport
     */
    public GitUpstreamResponse(int statusCode, String mediaType, InputStream stream, byte[] prefix,
            long consumedRequestBytes) {
        this.status = statusCode;
        this.contentType = mediaType;
        this.body = stream;
        this.requestPrefix = prefix.clone();
        this.requestBytes = consumedRequestBytes;
    }

    /**
     * Gives the upstream status.
     * @return the status
     */
    public int status() {
        return status;
    }

    /**
     * Gives the content type.
     * @return the content type, may be null
     */
    public String contentType() {
        return contentType;
    }

    /**
     * Gives the streaming body.
     * @return the body
     */
    public InputStream body() {
        return body;
    }

    /**
     * Gives the captured request prefix.
     * @return a copy of the prefix, empty when the request had no body
     */
    public byte[] requestPrefix() {
        return requestPrefix.clone();
    }

    /**
     * Gives the actual request body bytes consumed by the upstream transport.
     * @return consumed request bytes
     */
    public long requestBytes() {
        return requestBytes;
    }
}
