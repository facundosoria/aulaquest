package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * Configuration properties for external Git providers.
 */
@Configuration
@ConfigurationProperties(prefix = "app.git")
public class GitProviderProperties {

    /** Default fallback API base URL for GitHub. */
    public static final String DEFAULT_GITHUB_API_BASE_URL = "https://api.github.com";

    /** Default provider name when unspecified. */
    private String defaultProvider = "GITHUB";

    /** Provider configuration map keyed by provider name in lowercase. */
    private Map<String, ProviderConfig> providers = new HashMap<>(Map.of(
            "github", new ProviderConfig(DEFAULT_GITHUB_API_BASE_URL)
    ));

    /**
     * Gets the default provider type.
     *
     * @return default provider name
     */
    public String getDefaultProvider() {
        return defaultProvider;
    }

    /**
     * Sets the default provider type.
     *
     * @param paramDefaultProvider default provider name
     */
    public void setDefaultProvider(String paramDefaultProvider) {
        this.defaultProvider = paramDefaultProvider;
    }

    /**
     * Gets the provider configuration map.
     *
     * @return map of provider configs
     */
    public Map<String, ProviderConfig> getProviders() {
        return providers;
    }

    /**
     * Sets the provider configuration map.
     *
     * @param paramProviders map of provider configs
     */
    public void setProviders(Map<String, ProviderConfig> paramProviders) {
        this.providers = paramProviders;
    }

    /**
     * Resolves the API base URL for a given provider type.
     *
     * @param providerType provider type (e.g. GITHUB)
     * @return base URL or fallback default
     */
    public String resolveApiBaseUrl(String providerType) {
        if (providerType != null && providers != null) {
            ProviderConfig config = providers.get(providerType.toLowerCase(java.util.Locale.ROOT));
            if (config != null && config.getApiBaseUrl() != null && !config.getApiBaseUrl().isBlank()) {
                return config.getApiBaseUrl();
            }
        }
        return DEFAULT_GITHUB_API_BASE_URL;
    }

    /**
     * Configuration for a single Git provider.
     */
    public static class ProviderConfig {

        /** Base URL for the provider's API. */
        private String apiBaseUrl;

        /**
         * Default constructor.
         */
        public ProviderConfig() {
            // Default constructor for configuration properties binding.
        }

        /**
         * Parameterized constructor.
         *
         * @param paramApiBaseUrl API base URL
         */
        public ProviderConfig(String paramApiBaseUrl) {
            this.apiBaseUrl = paramApiBaseUrl;
        }

        /**
         * Gets the API base URL.
         *
         * @return API base URL
         */
        public String getApiBaseUrl() {
            return apiBaseUrl;
        }

        /**
         * Sets the API base URL.
         *
         * @param paramApiBaseUrl API base URL
         */
        public void setApiBaseUrl(String paramApiBaseUrl) {
            this.apiBaseUrl = paramApiBaseUrl;
        }
    }
}
