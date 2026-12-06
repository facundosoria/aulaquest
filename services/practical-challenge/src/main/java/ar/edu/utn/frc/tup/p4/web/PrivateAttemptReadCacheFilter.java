package ar.edu.utn.frc.tup.p4.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Prevents caching private attempt responses, including authorization errors.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PrivateAttemptReadCacheFilter extends OncePerRequestFilter {
    /**
     * The private attempt reads whose answer depends on the caller: the detail,
     * the correction, frozen-submission, grade-adjustment and re-correction reads,
     * and the student's published code reviews.
     */
    private final Pattern privateReads;

    /**
     * Resolves the same API prefix as the attempt controllers.
     * @param privatePath the configured private API prefix
     */
    public PrivateAttemptReadCacheFilter(@Value("${app.api.private-path}") String privatePath) {
        privateReads = Pattern.compile(Pattern.quote(privatePath) + "/(?:attempts/[^/]+"
                + "(?:/(?:correction(?:/summary)?|corrections/[^/]+|submission(?:/(?:files|diff))?|code-reviews))?"
                + "|assessment/attempts/[^/]+/(?:grade-adjustments|regrades(?:/[^/]+)?|code-reviews(?:/published)?))");
    }

    /** {@inheritDoc} */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!HttpMethod.GET.matches(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !privateReads.matcher(path).matches();
    }

    /** {@inheritDoc} */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        chain.doFilter(request, response);
    }
}
