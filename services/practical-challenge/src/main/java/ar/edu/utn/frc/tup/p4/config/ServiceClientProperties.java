package ar.edu.utn.frc.tup.p4.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Credentials and Gateway location used by outbound service calls.
 *
 * @param gatewayUrl the API Gateway base URL
 * @param clientId the registered service client identifier
 * @param clientSecret the secret supplied by the deployment secret store
 */
@ConfigurationProperties(prefix = "app")
@SuppressWarnings("PMD.UnusedAssignment")
public record ServiceClientProperties(String gatewayUrl, String clientId, String clientSecret) {

    /**
     * Validates non-secret values while allowing local fake mode to start
     * without a provisioned secret.
     */
    public ServiceClientProperties {
        if (gatewayUrl == null || gatewayUrl.isBlank()) {
            throw new IllegalArgumentException("app.gateway-url cannot be blank");
        }
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException("app.client-id cannot be blank");
        }
        clientSecret = clientSecret == null ? "" : clientSecret;
    }
}
