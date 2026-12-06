package ar.edu.utn.frc.tup.p4.configs;

import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Non-secret configuration of the GitHub App installation flow. The slug and
 * the public installation base are the only values needed to build the
 * authorization URL; the private key of the App is not available to this
 * service, so no provider call is made from here.
 */
@Component
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.git.github-app")
public class GitHubAppProperties {

    /** Default public installation base URL of GitHub Cloud. */
    public static final String DEFAULT_INSTALL_BASE_URL = "https://github.com";

    /** Slug of the GitHub App registered for the environment; blank disables the flow. */
    private String slug = "";

    /** Public base that hosts the GitHub App; override it for GitHub Enterprise. */
    private String installBaseUrl = DEFAULT_INSTALL_BASE_URL;

    /**
     * Gets the GitHub App slug.
     *
     * @return configured slug, possibly blank
     */
    public String getSlug() {
        return slug;
    }

    /**
     * Sets the GitHub App slug.
     *
     * @param paramSlug GitHub App slug
     */
    public void setSlug(String paramSlug) {
        this.slug = paramSlug;
    }

    /**
     * Gets the public installation base URL.
     *
     * @return installation base URL
     */
    public String getInstallBaseUrl() {
        return installBaseUrl;
    }

    /**
     * Sets the public installation base URL.
     *
     * @param paramInstallBaseUrl installation base URL
     */
    public void setInstallBaseUrl(String paramInstallBaseUrl) {
        this.installBaseUrl = paramInstallBaseUrl;
    }

    /**
     * Reports whether the flow can be started.
     *
     * @return {@code true} when the App slug has text
     */
    public boolean isConfigured() {
        return StringUtils.hasText(slug);
    }
}
