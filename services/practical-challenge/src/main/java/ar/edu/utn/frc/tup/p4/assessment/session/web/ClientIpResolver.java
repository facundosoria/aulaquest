package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;

/**
 * Works out the source of a request for the per-source limits (SES-002).
 *
 * <p>Behind the gateway the connection comes from the gateway itself, so the source
 * is read from a forwarded header. The <b>rightmost</b> value is used: it is the one
 * the last proxy added, while the values to its left are whatever the client sent and
 * can be forged. The gateway must therefore set or append the header (a platform ask,
 * T-006); without it every caller shares the gateway address.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ClientIpResolver {

    /** Longest source kept as a key, so a forged header cannot inflate the memory. */
    static final int MAX_LENGTH = 64;

    /** Name of the header the gateway forwards the source in. */
    private final String header;

    /**
     * Creates the resolver.
     * @param assessmentProperties module configuration
     */
    public ClientIpResolver(AssessmentProperties assessmentProperties) {
        this.header = assessmentProperties.session().rateLimit().sourceIpHeader();
    }

    /**
     * Resolves the source of a request.
     * @param request the request
     * @return the rightmost forwarded value, or the address of the connection when
     *         the header is missing or empty
     */
    public String resolve(HttpServletRequest request) {
        String forwarded = request.getHeader(header);
        if (forwarded != null) {
            String[] hops = forwarded.split(",");
            for (int i = hops.length - 1; i >= 0; i--) {
                String hop = hops[i].trim();
                if (!hop.isEmpty()) {
                    return hop.length() > MAX_LENGTH ? hop.substring(0, MAX_LENGTH) : hop;
                }
            }
        }
        return request.getRemoteAddr();
    }
}
