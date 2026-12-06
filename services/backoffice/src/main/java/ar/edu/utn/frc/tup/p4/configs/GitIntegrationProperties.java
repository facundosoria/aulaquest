package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Non-secret settings of the organization Git integration. The GitHub App itself,
 * its permissions and its private key live outside this repository.
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@Component
@ConfigurationProperties(prefix = "app.git-integration")
public class GitIntegrationProperties {

    /** Default installation URL base of GitHub Cloud. */
    public static final String DEFAULT_INSTALL_BASE_URL = "https://github.com";

    /** Default API base URL of GitHub Cloud. */
    public static final String DEFAULT_API_BASE_URL = "https://api.github.com";

    /** Default lifetime of the installation state, in minutes. */
    private static final long DEFAULT_STATE_TTL_MINUTES = 15;

    /** Slug of the GitHub App configured for this environment; blank until configured. */
    private String appSlug = "";

    /** Base of the installation URL, without a trailing slash. */
    @NotBlank
    private String installBaseUrl = DEFAULT_INSTALL_BASE_URL;

    /** Base URL of the provider API stored with the integration. */
    @NotBlank
    private String apiBaseUrl = DEFAULT_API_BASE_URL;

    /**
     * Configured frontend origin used as the redirect allowlist of the callback.
     * It must be a bare http(s) origin; the organization route comes from the flow.
     */
    private String frontendReturnUrl = "";

    /** Courses callback for foreign states; blank keeps legacy behavior. */
    private String courseCallbackUrl = "";

    /** Lifetime of the single-use state. */
    @NotNull
    private Duration stateTtl = Duration.ofMinutes(DEFAULT_STATE_TTL_MINUTES);
}
