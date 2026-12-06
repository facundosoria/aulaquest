package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

/**
 * Works out the source of a bootstrap exchange for the per-source limit.
 * Behind the gateway the connection comes from the gateway itself, so the
 * rightmost forwarded value is used: it is the one the last proxy added, while
 * the values to its left can be forged by the client.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitSourceResolver {

    /** Longest source kept as a key, so a forged header cannot inflate the memory. */
    static final int MAX_LENGTH = 64;

    /** Header the gateway forwards the source in. */
    private final String header;

    /**
     * Creates the resolver.
     * @param properties module configuration
     */
    public TeacherGitSourceResolver(TeacherGitCredentialProperties properties) {
        this.header = properties.exchange().sourceHeader();
    }

    /**
     * Resolves the source of a request.
     * @param request the request
     * @return the rightmost forwarded value, or the connection address when the header is absent
     */
    public String resolve(HttpServletRequest request) {
        String forwarded = request.getHeader(header);
        int end = forwarded == null ? 0 : forwarded.length();
        while (end > 0) {
            int comma = forwarded.lastIndexOf(',', end - 1);
            String hop = forwarded.substring(comma + 1, end).trim();
            if (!hop.isEmpty()) {
                return hop.substring(0, Math.min(hop.length(), MAX_LENGTH));
            }
            end = comma;
        }
        return request.getRemoteAddr();
    }
}
