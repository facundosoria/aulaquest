package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.configs.GitHubAppProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Protocol adapter of the GitHub App installation setup URL. It builds the
 * public authorization URL and parses the callback fields, and it performs no
 * provider call: this service has no GitHub App private key, so it cannot
 * verify that an installation id belongs to an organization. That trust must
 * come from the single-use flow state of the cohort and from the authorized
 * cohort configuration, never from browser input.
 */
@Component
public class GitHubAppInstallationAdapter {

    /** Digits of a positive signed 64-bit installation id. */
    private static final Pattern INSTALLATION_ID_PATTERN = Pattern.compile("\\d{1,19}");

    /** Smallest accepted installation id. */
    private static final long MIN_INSTALLATION_ID = 1L;

    /** Largest value of a positive signed 64-bit installation id. */
    private static final BigInteger MAX_INSTALLATION_ID = BigInteger.valueOf(Long.MAX_VALUE);

    /** Configuration of the App slug and the public installation base. */
    private final GitHubAppProperties properties;

    /**
     * Creates the adapter.
     *
     * @param paramProperties non-secret GitHub App properties
     */
    public GitHubAppInstallationAdapter(GitHubAppProperties paramProperties) {
        this.properties = paramProperties;
    }

    /**
     * Builds the public URL that starts the GitHub App installation.
     *
     * @param state single-use state generated and persisted by the cohort flow
     * @return authorization URL that carries no credentials
     */
    public String buildInstallationUrl(String state) {
        if (!properties.isConfigured()) {
            throw new GitHubAppInstallationException(GitHubAppInstallationException.Reason.NOT_CONFIGURED);
        }
        if (!StringUtils.hasText(state)) {
            throw new GitHubAppInstallationException(GitHubAppInstallationException.Reason.INVALID_STATE);
        }
        return UriComponentsBuilder.fromUriString(installBase())
                .pathSegment("apps", properties.getSlug().trim(), "installations", "new")
                .queryParam("state", state)
                .encode()
                .build()
                .toUriString();
    }

    /**
     * Parses callback fields; a blank installation id means cancellation.
     * @param installationId raw {@code installation_id}
     * @param setupAction informational {@code setup_action}
     * @return validated id and action, or empty on cancellation
     */
    public Optional<Callback> parseCallback(String installationId, String setupAction) {
        if (!StringUtils.hasText(installationId)) {
            return Optional.empty();
        }
        String trimmedId = installationId.trim();
        if (!INSTALLATION_ID_PATTERN.matcher(trimmedId).matches()) {
            throw new GitHubAppInstallationException(
                    GitHubAppInstallationException.Reason.INVALID_INSTALLATION_ID);
        }
        BigInteger candidate = new BigInteger(trimmedId);
        if (candidate.compareTo(MAX_INSTALLATION_ID) > 0
                || candidate.compareTo(BigInteger.valueOf(MIN_INSTALLATION_ID)) < 0) {
            throw new GitHubAppInstallationException(
                    GitHubAppInstallationException.Reason.INVALID_INSTALLATION_ID);
        }
        return Optional.of(new Callback(candidate.longValue(), SetupAction.from(setupAction)));
    }

    private String installBase() {
        String base = properties.getInstallBaseUrl();
        if (!StringUtils.hasText(base)) {
            return GitHubAppProperties.DEFAULT_INSTALL_BASE_URL;
        }
        return base.trim().replaceAll("/+$", "");
    }

    /**
     * Callback fields after protocol validation. It intentionally carries no
     * organization: the organization must be read from the trusted cohort flow.
     *
     * @param installationId positive GitHub installation id
     * @param setupAction action reported by GitHub, informational
     */
    public record Callback(long installationId, SetupAction setupAction) {
    }

    /**
     * Action reported by GitHub in the setup callback. It is informational and
     * never an authorization by itself.
     */
    public enum SetupAction {

        /** A new installation was created. */
        INSTALL,

        /** An existing installation was updated. */
        UPDATE,

        /** Any other or missing value. */
        UNKNOWN;

        /**
         * Maps the raw GitHub value.
         *
         * @param value raw {@code setup_action}
         * @return the matching action, or {@link #UNKNOWN}
         */
        static SetupAction from(String value) {
            if (!StringUtils.hasText(value)) {
                return UNKNOWN;
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "install" -> INSTALL;
                case "update" -> UPDATE;
                default -> UNKNOWN;
            };
        }
    }
}
