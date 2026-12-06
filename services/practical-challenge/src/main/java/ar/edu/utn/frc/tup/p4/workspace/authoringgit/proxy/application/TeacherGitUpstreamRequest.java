package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import java.io.InputStream;

/**
 * A request to the canonical upstream repository of a challenge. The URL and
 * the server-side authorization are resolved from the challenge, never from the
 * client path.
 *
 * @param method HTTP method
 * @param url canonical upstream URL
 * @param headers safe headers to forward
 * @param body request body, or null
 * @param bodyLength declared body length, negative when unknown
 * @param authorization server-side Authorization header value
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitUpstreamRequest(String method, String url, java.util.Map<String, String> headers,
        InputStream body, long bodyLength, String authorization) {

    /** Keeps the headers immutable. */
    public TeacherGitUpstreamRequest {
        headers = java.util.Map.copyOf(headers);
    }

    @Override
    public String toString() {
        return "TeacherGitUpstreamRequest[" + method + " redacted]";
    }
}
