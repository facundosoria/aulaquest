package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

/**
 * Helpers of the A &lt;-&gt; B isolation scenarios: a request as a person of an
 * organization, and the comparison of two error bodies that may differ only in
 * what is different by nature in every response (instant and request id).
 */
public final class IsolationHttp {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private IsolationHttp() {
    }

    /**
     * Adds the identity headers the gateway sends for a person of an organization.
     *
     * @param request request to decorate
     * @param organizationId organization of the person, or {@code null} to send no organization
     * @param userId user identifier
     * @param roles comma separated roles
     * @return the same request
     */
    public static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, UUID organizationId,
                                                   String userId, String roles) {
        MockHttpServletRequestBuilder decorated = request
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles);
        return organizationId == null ? decorated
                : decorated.header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString());
    }

    /**
     * Parses an error body and drops the fields that differ between any two responses.
     *
     * @param body response body
     * @return the body as a tree without {@code timestamp} and {@code request_id}
     * @throws Exception when the body is not JSON
     */
    public static JsonNode comparable(String body) throws Exception {
        ObjectNode node = (ObjectNode) MAPPER.readTree(body);
        node.remove("timestamp");
        node.remove("request_id");
        return node;
    }
}
