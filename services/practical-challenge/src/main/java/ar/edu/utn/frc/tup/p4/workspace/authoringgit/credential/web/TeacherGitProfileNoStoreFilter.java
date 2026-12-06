package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Marks every answer of the new profile APIs as {@code no-store} before the
 * rest of the chain runs, so success bodies, the 204 of a deletion, the
 * problem+json of the advices and the 401/403 written by the security layer
 * never reach a cache.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitProfileNoStoreFilter extends OncePerRequestFilter {

    /** Paths of the new profile APIs, relative to the private prefix. */
    private static final List<String> PROFILE_PATHS = List.of("/git-local/authorizations",
            "/git-local/credential-groups", "/git-local/activity");

    /** Repository of the new profile APIs, including the private prefix. */
    private final List<String> prefixes;

    /**
     * Creates the filter.
     * @param privatePath configured private API prefix
     */
    public TeacherGitProfileNoStoreFilter(@Value("${app.api.private-path}") String privatePath) {
        String base = privatePath.endsWith("/") ? privatePath.substring(0, privatePath.length() - 1) : privatePath;
        this.prefixes = PROFILE_PATHS.stream().map(path -> base + path).toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        if (prefixes.stream().anyMatch(uri::startsWith)) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        }
        chain.doFilter(request, response);
    }
}
