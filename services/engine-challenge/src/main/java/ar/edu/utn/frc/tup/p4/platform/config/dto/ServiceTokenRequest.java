package ar.edu.utn.frc.tup.p4.platform.config.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/** Client-credentials grant sent to the Users token endpoint.
 * @param clientId registered client id
 * @param clientSecret runtime client secret
 * @param grantType OAuth grant type
 * @param scope destination scope
 * @param audience destination service id
 * @param organizationId organization the token acts in, null for a global token
 * @param onBehalfOf acting person the service delegates to, null for a plain machine call
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
// PMD.CommentSize conflicts with the per-component javadoc Checkstyle requires.
@SuppressWarnings("PMD.CommentSize")
public record ServiceTokenRequest(
        @JsonProperty("client_id")
        String clientId,
        @JsonProperty("client_secret")
        String clientSecret,
        @JsonProperty("grant_type")
        String grantType,
        String scope,
        String audience,
        @JsonProperty("organization_id")
        UUID organizationId,
        @JsonProperty("on_behalf_of")
        UUID onBehalfOf) {
}
