package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Authenticates the seeded demo student when no gateway is in front of the
 * service: a request without identity headers receives the headers the
 * gateway would have injected, so the real {@code GatewayIdentityFilter} and
 * every existing controller work unchanged. A request that already carries
 * a principal type is left as it is.
 *
 * <p>Anonymous access is only safe because the demo binds to the loopback
 * interface (see {@link DemoEnvironmentPostProcessor}); exposing it to a
 * network requires real authentication and an isolated sandbox.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class DemoIdentityFilter extends OncePerRequestFilter {

    /**
     * Headers the gateway would have injected for the demo student.
     */
    private static final Map<String, String> DEMO_HEADERS = Map.of(
            IdentityHeaders.PRINCIPAL_TYPE, "user",
            IdentityHeaders.USER_ID, DemoMode.STUDENT_ID,
            IdentityHeaders.USER_ROLES, "STUDENT",
            IdentityHeaders.ORGANIZATION_ID, DemoMode.ORGANIZATION_ID);

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        if (request.getHeader(IdentityHeaders.PRINCIPAL_TYPE) != null) {
            chain.doFilter(request, response);
            return;
        }
        chain.doFilter(new DemoHeadersRequest(request), response);
    }

    /**
     * Request that adds the demo identity headers on top of the real ones.
     */
    private static final class DemoHeadersRequest extends HttpServletRequestWrapper {

        DemoHeadersRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getHeader(String name) {
            String demo = demoValue(name);
            return demo != null ? demo : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            String demo = demoValue(name);
            return demo != null ? Collections.enumeration(List.of(demo)) : super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Map<String, String> names = new LinkedHashMap<>();
            Collections.list(super.getHeaderNames()).forEach(name -> names.put(name.toLowerCase(Locale.ROOT), name));
            DEMO_HEADERS.keySet().forEach(name -> names.putIfAbsent(name.toLowerCase(Locale.ROOT), name));
            return Collections.enumeration(names.values());
        }

        private String demoValue(String name) {
            return DEMO_HEADERS.entrySet().stream()
                    .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }
    }
}
