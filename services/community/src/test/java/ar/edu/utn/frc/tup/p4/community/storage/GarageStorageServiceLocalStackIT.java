package ar.edu.utn.frc.tup.p4.community.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Test de integracion contra S3 real en Testcontainers (LocalStack 3.4).
 * Cumple el criterio de terminado de Taiga #9622 (HU-C3.1-T1):
 * firmar PUT, subir con la URL, HEAD, promover y borrar.
 */
@Testcontainers
class GarageStorageServiceLocalStackIT {

    private static final String BUCKET_NAME = "community-attachments";
    private static final int S3_PORT = 4566;

    @SuppressWarnings("resource")
    private static final GenericContainer<?> LOCALSTACK =
            new GenericContainer<>(DockerImageName.parse("localstack/localstack:3.4"))
                    .withExposedPorts(S3_PORT)
                    .withEnv("SERVICES", "s3")
                    .waitingFor(Wait.forLogMessage(".*Ready\\.\n", 1));

    private static S3Client s3Client;
    private static S3Presigner s3Presigner;
    private static GarageStorageService storageService;
    private static HttpClient httpClient;

    @BeforeAll
    static void setUp() {
        LOCALSTACK.start();

        final String endpoint = "http://" + LOCALSTACK.getHost() + ":" + LOCALSTACK.getMappedPort(S3_PORT);
        final AwsBasicCredentials credentials = AwsBasicCredentials.create("test", "test");
        final S3Configuration s3Config = S3Configuration.builder()
                .pathStyleAccessEnabled(true)
                .build();

        s3Client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .serviceConfiguration(s3Config)
                .build();

        s3Presigner = S3Presigner.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .serviceConfiguration(s3Config)
                .build();

        s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET_NAME).build());

        storageService = new GarageStorageService(s3Client, s3Presigner, BUCKET_NAME);
        httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @AfterAll
    static void tearDown() {
        if (s3Presigner != null) {
            s3Presigner.close();
        }
        if (s3Client != null) {
            s3Client.close();
        }
        if (LOCALSTACK.isRunning()) {
            LOCALSTACK.stop();
        }
    }

    @Test
    @DisplayName("Ciclo completo S3: presignPut, HTTP PUT real, HEAD, promote, presignGet y delete")
    void fullS3UploadPromoteDownloadDeleteCycle() throws Exception {
        final String pendingKey = "pending/cohort-1/post-10/file-uuid-1.txt";
        final String finalKey = "attachments/cohort-1/post-10/file-uuid-1.txt";
        final byte[] content = "Contenido de prueba para el adjunto".getBytes(StandardCharsets.UTF_8);
        final String contentType = "text/plain";

        // 1. Firmar URL de subida (PUT)
        final PresignedUrlDto presignedPut = storageService.presignPut(
                pendingKey, contentType, content.length, Duration.ofMinutes(1));
        assertThat(presignedPut.url()).contains(BUCKET_NAME);
        assertThat(presignedPut.expiresAt()).isNotNull();

        // 2. Subir directamente vía HTTP PUT con HttpClient
        final HttpRequest putRequest = HttpRequest.newBuilder()
                .uri(URI.create(presignedPut.url()))
                .header("Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content))
                .build();

        final HttpResponse<Void> putResponse = httpClient.send(putRequest, HttpResponse.BodyHandlers.discarding());
        assertThat(putResponse.statusCode()).isIn(200, 204);

        // 3. Verificar metadatos del objeto pendiente con HEAD
        final Optional<StoredObject> pendingHead = storageService.head(pendingKey);
        assertThat(pendingHead).isPresent();
        assertThat(pendingHead.get().size()).isEqualTo(content.length);
        assertThat(pendingHead.get().contentType()).isEqualTo(contentType);

        // 4. Promover a la clave definitiva (copiar y borrar el pendiente)
        storageService.promote(pendingKey, finalKey);

        // 5. Verificar que el pendiente ya no existe y el definitivo sí
        assertThat(storageService.head(pendingKey)).isEmpty();
        final Optional<StoredObject> finalHead = storageService.head(finalKey);
        assertThat(finalHead).isPresent();
        assertThat(finalHead.get().size()).isEqualTo(content.length);

        // 6. Generar URL de descarga GET y verificar contenido mediante HTTP GET
        final PresignedUrlDto presignedGet = storageService.presignGet(
                finalKey, Duration.ofHours(1), "archivo.txt");
        final HttpRequest getRequest = HttpRequest.newBuilder()
                .uri(URI.create(presignedGet.url()))
                .GET()
                .build();
        final HttpResponse<String> getResponse = httpClient.send(getRequest, HttpResponse.BodyHandlers.ofString());
        assertThat(getResponse.statusCode()).isEqualTo(200);
        assertThat(getResponse.body()).isEqualTo("Contenido de prueba para el adjunto");

        // 7. Borrar objeto definitivo
        storageService.delete(finalKey);
        assertThat(storageService.head(finalKey)).isEmpty();
    }

    @Test
    @DisplayName("HEAD retorna vacio para objeto inexistente")
    void headReturnsEmptyForNonExistentKey() {
        final Optional<StoredObject> result = storageService.head("non-existent-key-123.txt");
        assertThat(result).isEmpty();
    }
}
