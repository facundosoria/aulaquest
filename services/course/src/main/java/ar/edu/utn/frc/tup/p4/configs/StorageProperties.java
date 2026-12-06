package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.util.StringUtils;

/**
 * @param endpoint object storage (Garage, S3 API) endpoint this service calls
 * @param publicEndpoint endpoint the browser reaches; URLs are signed against it
 * @param region signing region, whatever Garage was configured with
 * @param bucket bucket that holds every file of this service
 * @param accessKey access key id; blank still starts, files then answer 503
 * @param secretKey secret access key, may be blank
 */
// One @param per component, as a record needs; no room left for a summary.
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String endpoint,
                                @Name("public-endpoint") String publicEndpoint,
                                String region,
                                String bucket,
                                @Name("access-key") String accessKey,
                                @Name("secret-key") String secretKey) {

    /**
     * Fails the startup, naming the property, when a required value is blank.
     */
    public StorageProperties {
        requireText(endpoint, "app.storage.endpoint");
        requireText(publicEndpoint, "app.storage.public-endpoint");
        requireText(region, "app.storage.region");
        requireText(bucket, "app.storage.bucket");
    }

    /**
     * @return {@code true} when both keys are present; otherwise storage is disabled
     */
    public boolean configured() {
        return StringUtils.hasText(accessKey) && StringUtils.hasText(secretKey);
    }

    private static void requireText(String value, String property) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(property + " must not be blank");
        }
    }
}
