package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sample micro-to-micro client towards users-service. It requests a
 * service token via the Gateway and with it calls the profile, always
 * through the Gateway. Never directly to the target microservice.
 */
@RestController
@RequestMapping("${app.api.private-path}/client")
public class UsersClient {

    /**
     * Client logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(UsersClient.class);

    /**
     * HTTP client with the gateway baseUrl.
     */
    private final RestClient http;

    /** Shared org-aware service-token provider. */
    private final ServiceTokenClient tokens;

    /** Trusted organization supplied by the request context. */
    private final OrganizationAccess organizationAccess;

    /**
     * Creates the client with its service credentials.
     * @param restClient HTTP client pointed at the gateway
     * @param serviceTokens shared token provider
     * @param organizationIdentity trusted request organization
     */
    public UsersClient(RestClient restClient, ServiceTokenClient serviceTokens, OrganizationAccess organizationIdentity) {
        this.http = restClient;
        this.tokens = serviceTokens;
        this.organizationAccess = organizationIdentity;
    }

    /**
     * Requests the users-service profile through the gateway.
     * @param id the id of the requested user
     * @return the obtained token and profile, or the recorded failure
     */
    @GetMapping("/profile/{id}")
    @PreAuthorize("isAuthenticated() and #id == authentication.name")
    public Map<String, Object> fetchUserProfile(@PathVariable String id) {
        Map<String, Object> result = new LinkedHashMap<>();
        UUID organizationId = organizationAccess.currentPersonOrganization();

        String token;
        try {
            // `audience` = serviceId of the TARGET and it must match the
            // catalog one for the scope (otherwise -> 400). One token per audience.
            token = tokens.tokenForGatewayPeer("users-service", "users.profile.read", organizationId);
            result.put("token", "obtained");
        } catch (Exception e) {
            LOG.warn("Could not obtain the service token", e);
            result.put("token", "FAILED: " + e.getMessage());
            return result;
        }

        try {
            Object profile = http.get()
                    .uri("/api/users/profile/{id}?organization_id={organizationId}", id, organizationId)
                    .header("Authorization", "Bearer " + token)
                    .retrieve()
                    .body(Object.class);
            result.put("profile", profile);
        } catch (Exception e) {
            LOG.warn("The token was issued but the call failed", e);
            result.put("profile", "FAILED: " + e.getMessage());
        }
        return result;
    }

}
