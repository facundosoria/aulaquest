package ar.edu.utn.frc.tup.p4.assessment.git.domain;

/**
 * Streams a Smart HTTP conversation to the upstream Git provider (GIT-022). The
 * adapter relays the request body and the response body chunk by chunk, holds no
 * repository on disk and stores no file content, and it enforces the configured
 * pack-size limit while it streams.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GitUpstreamPort {

    /**
     * Relays a request upstream and opens its response.
     * @param request the streaming request
     * @return the streaming response, whose body the caller must close
     * @throws GitProxyException when the upstream fails, refuses, or the pack is too large
     */
    GitUpstreamResponse exchange(GitUpstreamRequest request);
}
