package ar.edu.utn.frc.tup.p4.community.storage;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Configuracion de clientes S3 para Garage.
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class S3StorageConfig {

    /**
     * Construye el cliente S3 para llamadas internas.
     *
     * @param endpoint endpoint interno del servicio de almacenamiento
     * @param region region del bucket de almacenamiento
     * @param accessKey clave de acceso para autenticacion
     * @param secretKey clave secreta para autenticacion
     * @return instancia de S3Client configurada
     */
    @Bean
    public S3Client s3Client(@Value("${app.storage.s3.endpoint}") String endpoint,
                             @Value("${app.storage.s3.region}") String region,
                             @Value("${app.storage.s3.access-key}") String accessKey,
                             @Value("${app.storage.s3.secret-key}") String secretKey) {
        AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKey, secretKey);
        S3Configuration serviceConfiguration = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build();

        return S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .serviceConfiguration(serviceConfiguration)
                .build();
    }

    /**
     * Construye el S3Presigner para URLs de descarga.
     *
     * @param publicEndpoint endpoint publico accesible desde el navegador
     * @param region region del bucket de almacenamiento
     * @param accessKey clave de acceso para autenticacion
     * @param secretKey clave secreta para autenticacion
     * @return instancia de S3Presigner configurada
     */
    @Bean
    public S3Presigner s3Presigner(@Value("${app.storage.s3.public-endpoint}") String publicEndpoint,
                                   @Value("${app.storage.s3.region}") String region,
                                   @Value("${app.storage.s3.access-key}") String accessKey,
                                   @Value("${app.storage.s3.secret-key}") String secretKey) {
        AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKey, secretKey);
        S3Configuration serviceConfiguration = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build();

        return S3Presigner.builder()
                .endpointOverride(URI.create(publicEndpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .serviceConfiguration(serviceConfiguration)
                .build();
    }
}
