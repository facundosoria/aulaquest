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
import java.util.regex.Pattern;

/**
 * Marks the bootstrap creation and exchange answers as {@code no-store} before
 * the rest of the chain runs, so the 201/200 bodies and also the validation,
 * media-negotiation, authentication and advice errors never reach a cache.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitBootstrapNoStoreFilter extends OncePerRequestFilter {

    /** Suffix of the bootstrap exchange route. */
    private static final String EXCHANGE_SUFFIX = "/git-local/bootstrap/exchange";

    /** Middle segment of the creation route, between the prefix and the challenge id. */
    private static final String CHALLENGES_SEGMENT = "/challenges/";

    /** Suffix of the challenge authorization creation route. */
    private static final String AUTHORIZATIONS_SUFFIX = "/git-local/authorizations";

    /** Exact exchange route, including the private prefix. */
    private final String exchange;

    /** Creation route pattern, including the private prefix and the challenge id. */
    private final Pattern creation;

    /**
     * Creates the filter.
     * @param privatePath configured private API prefix
     */
    public TeacherGitBootstrapNoStoreFilter(@Value("${app.api.private-path}") String privatePath) {
        String base = privatePath.endsWith("/") ? privatePath.substring(0, privatePath.length() - 1) : privatePath;
        this.exchange = base + EXCHANGE_SUFFIX;
        this.creation = Pattern.compile(Pattern.quote(base + CHALLENGES_SEGMENT) + "[^/]+"
                + Pattern.quote(AUTHORIZATIONS_SUFFIX) + "/?");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (isIssuance(request.getMethod(), request.getRequestURI())) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        }
        chain.doFilter(request, response);
    }

    private boolean isIssuance(String method, String uri) {
        if (!"POST".equalsIgnoreCase(method)) {
            return false;
        }
        return (exchange + "/").equals(uri) || exchange.equals(uri) || creation.matcher(uri).matches();
    }
}
