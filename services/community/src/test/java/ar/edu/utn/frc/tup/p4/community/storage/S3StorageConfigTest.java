package ar.edu.utn.frc.tup.p4.community.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Unit tests for {@link S3StorageConfig}.
 * Covers average, boundary and error cases when constructing S3Client and S3Presigner beans.
 */
class S3StorageConfigTest {

    private final S3StorageConfig config = new S3StorageConfig();

    @Test
    @DisplayName("Caso promedio: construye S3Client y S3Presigner con endpoints interno y público distintos")
    void createsS3ClientAndPresignerWithDistinctEndpoints() {
        try (S3Client client = config.s3Client(
                "http://garage:3900", "garage", "access-key-1", "secret-key-1");
             S3Presigner presigner = config.s3Presigner(
                     "http://192.0.2.16:3900", "garage", "access-key-1", "secret-key-1")) {

            assertThat(client).isNotNull();
            assertThat(client.serviceClientConfiguration().endpointOverride())
                    .contains(URI.create("http://garage:3900"));
            assertThat(client.serviceClientConfiguration().region().id())
                    .isEqualTo("garage");

            assertThat(presigner).isNotNull();
        }
    }

    @Test
    @DisplayName("Caso borde: soporta endpoints locales con puerto efímero y región estándar us-east-1")
    void supportsLocalhostEphemeralPortAndStandardRegion() {
        try (S3Client client = config.s3Client(
                "http://127.0.0.1:4566", "us-east-1", "test", "test");
             S3Presigner presigner = config.s3Presigner(
                     "http://127.0.0.1:4566", "us-east-1", "test", "test")) {

            assertThat(client.serviceClientConfiguration().endpointOverride())
                    .contains(URI.create("http://127.0.0.1:4566"));
            assertThat(presigner).isNotNull();
        }
    }

    @Test
    @DisplayName("Caso error: URI malformada en endpoint o public-endpoint lanza IllegalArgumentException")
    void throwsOnMalformedEndpointUri() {
        assertThatThrownBy(() -> config.s3Client("http://[::1", "garage", "ak", "sk"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> config.s3Presigner("http://[::1", "garage", "ak", "sk"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
