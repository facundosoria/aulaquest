package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Service client of the Backoffice for client_credentials tokens
 * (app.integration.service-client). The secret comes from Vault, never
 * from a versioned file.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@ConfigurationProperties(prefix = "app.integration.service-client")
public class ServiceClientProperties {

    /** Default margin, in seconds, to renew a token before it expires. */
    private static final long DEFAULT_EXPIRY_SKEW_SECONDS = 30L;

    /** Token endpoint, relative to the Gateway base URL. */
    @NotBlank
    private String tokenPath = "/api/users/public/auth/token";

    /** Client id registered by Identity: the Eureka id of the service. */
    private String clientId = "";

    /** Client secret delivered through Vault; empty when not provisioned. */
    private String clientSecret = "";

    /** Seconds before exp at which a cached token is renewed. */
    @Min(0)
    private long expirySkewSeconds = DEFAULT_EXPIRY_SKEW_SECONDS;

    /**
     * Tells whether the client id and the secret were provisioned.
     *
     * @return true when both values are present
     */
    public boolean isProvisioned() {
        return StringUtils.hasText(clientId) && StringUtils.hasText(clientSecret);
    }
}
