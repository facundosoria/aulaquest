package ar.edu.utn.frc.tup.p4.community.attachments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.community.attachments.repositories.AttachmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.integration.users.UsersClient;
import ar.edu.utn.frc.tup.p4.community.storage.StoragePort;
import ar.edu.utn.frc.tup.p4.community.storage.StoredObject;
import ar.edu.utn.frc.tup.p4.community.support.AbstractRealClientsIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.IdentityRequests;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end integration tests for the two-step attachment upload flow
 * (Taiga #9625 / HU-C3.1-T4) against both PostgreSQL 16 and a real S3
 * server in Testcontainers (LocalStack S3), using the production
 * {@code S3StorageConfig} and {@code GarageStorageService} beans without mocks:
 * request a presigned upload URL, upload bytes via HTTP PUT, confirm the
 * upload, and verify that the object is promoted to {@code attachments/}
 * and removed from {@code pending/}.
 */
class AttachmentUploadLocalStackIT extends AbstractRealClientsIntegrationTest {

    private static final String BASE = "/api/community/posts/{postId}/attachments";
    private static final String BUCKET_NAME = "community-attachments";
    private static final int S3_PORT = 4566;
    private static final long MAX_SIZE_BYTES = 5L * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @SuppressWarnings("resource")
    private static final GenericContainer<?> LOCALSTACK =
            new GenericContainer<>(DockerImageName.parse("localstack/localstack:3.4"))
                    .withExposedPorts(S3_PORT)
                    .withEnv("SERVICES", "s3")
                    .waitingFor(Wait.forLogMessage(".*Ready\\.\n", 1));

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    static {
        LOCALSTACK.start();
    }

    @DynamicPropertySource
    static void configureS3(final DynamicPropertyRegistry registry) {
        final String endpoint = "http://" + LOCALSTACK.getHost() + ":" + LOCALSTACK.getMappedPort(S3_PORT);
        registry.add("app.storage.s3.endpoint", () -> endpoint);
        registry.add("app.storage.s3.public-endpoint", () -> endpoint);
        registry.add("app.storage.s3.bucket", () -> BUCKET_NAME);
        registry.add("app.storage.s3.region", () -> "us-east-1");
        registry.add("app.storage.s3.access-key", () -> "test");
        registry.add("app.storage.s3.secret-key", () -> "test");
    }

    @Autowired
    private S3Client s3Client;

    @Autowired
    private StoragePort storagePort;

    @Autowired
    private AttachmentJpaRepository attachments;

    @MockitoBean
    private CohortMembershipPort cohortMembershipPort;

    @MockitoBean
    private UsersClient usersClient;

    private UUID author;
    private UUID cohortId;
    private UUID postId;

    @BeforeEach
    void setUp() {
        ensureBucketAndCleanObjects();

        author = UUID.randomUUID();
        cohortId = UUID.randomUUID();
        postId = UUID.randomUUID();
        final UUID forumId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, 'Adjuntos S3', ?)",
                cohortId, UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID);
        jdbc.update("INSERT INTO forums (id, cohort_id, title, created_by_user_id) VALUES (?, ?, 'General', ?)",
                forumId, cohortId, author);
        jdbc.update("INSERT INTO posts (id, cohort_id, forum_id, author_user_id, post_type, title, "
                        + "content_markdown, status) VALUES (?, ?, ?, ?, 'QUESTION', 'Pregunta con adjunto', "
                        + "'Detalle del problema con archivo adjunto', 'OPEN')",
                postId, cohortId, forumId, author);

        when(cohortMembershipPort.findRole(any(), any())).thenReturn(Optional.of("STUDENT"));
    }

    @Test
    @DisplayName("Promedio (CA1 + Extras): pedir URL, subir .java de 2 KB por HTTP PUT, confirmar y verificar "
            + "que queda en attachments/, no en pending/ y listado en el hilo")
    void uploadsAndConfirmsAJavaFileEndToEndAndListsItInTheThread() throws Exception {
        final byte[] javaPayload = buildJavaPayload(2048);
        final String contentType = "text/x-java";

        // 1. Request presigned PUT upload URL via REST endpoint
        final MvcResult uploadUrlResult = uploadUrl(author, "Main.java", contentType, javaPayload.length)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").isNotEmpty())
                .andExpect(jsonPath("$.upload_url").isNotEmpty())
                .andExpect(jsonPath("$.content_type").value(contentType))
                .andExpect(jsonPath("$.required_headers['Content-Type']").value(contentType))
                .andExpect(jsonPath("$.expires_at").isNotEmpty())
                .andReturn();

        final JsonNode uploadUrlJson = JSON.readTree(uploadUrlResult.getResponse().getContentAsString());
        final UUID uploadId = UUID.fromString(uploadUrlJson.get("upload_id").asString());
        final String presignedPutUrl = uploadUrlJson.get("upload_url").asString();
        final String signedContentType = uploadUrlJson.get("required_headers").get("Content-Type").asString();

        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + uploadId;

        assertThat(presignedPutUrl).contains(BUCKET_NAME).contains(pendingKey);
        assertThat(storagePort.head(pendingKey)).isEmpty();
        assertThat(storagePort.head(finalKey)).isEmpty();

        // 2. Upload file directly to S3 via HTTP PUT without Authorization or cookies
        final HttpRequest putRequest = HttpRequest.newBuilder()
                .uri(URI.create(presignedPutUrl))
                .header("Content-Type", signedContentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(javaPayload))
                .build();
        final HttpResponse<Void> putResponse = HTTP_CLIENT.send(putRequest, HttpResponse.BodyHandlers.discarding());
        assertThat(putResponse.statusCode()).isIn(200, 204);

        // Before confirmation: object is in pending/ and not yet in attachments/
        assertThat(storagePort.head(pendingKey))
                .isPresent()
                .get()
                .satisfies(stored -> {
                    assertThat(stored.size()).isEqualTo(javaPayload.length);
                    assertThat(stored.contentType()).isEqualTo(contentType);
                });
        assertThat(storagePort.head(finalKey)).isEmpty();

        // 3. Confirm upload via REST endpoint
        final MvcResult registerResult = register(author, uploadId, "Main.java")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.post_id").value(postId.toString()))
                .andExpect(jsonPath("$.filename").value("Main.java"))
                .andExpect(jsonPath("$.file_size").value(2048))
                .andExpect(jsonPath("$.content_type").value(contentType))
                .andExpect(jsonPath("$.created_at").isNotEmpty())
                .andReturn();

        final UUID attachmentId = UUID.fromString(
                JSON.readTree(registerResult.getResponse().getContentAsString()).get("id").asString());

        // 4. Verify in S3 that object is in attachments/ and NO LONGER in pending/
        assertThat(storagePort.head(pendingKey)).isEmpty();
        assertThat(listKeysWithPrefix("pending/")).isEmpty();

        final Optional<StoredObject> promotedObject = storagePort.head(finalKey);
        assertThat(promotedObject).isPresent();
        assertThat(promotedObject.get().size()).isEqualTo(2048L);
        assertThat(promotedObject.get().contentType()).isEqualTo(contentType);
        assertThat(listKeysWithPrefix("attachments/")).containsExactly(finalKey);

        // 5. Verify PostgreSQL row and GET /api/community/posts/{postId} thread listing (CA1)
        assertThat(attachments.findByPostId(postId)).singleElement().satisfies(row -> {
            assertThat(row.getId()).isEqualTo(attachmentId);
            assertThat(row.getFilename()).isEqualTo("Main.java");
            assertThat(row.getFileSize()).isEqualTo(2048L);
            assertThat(row.getContentType()).isEqualTo(contentType);
            assertThat(row.getS3ObjectKey()).isEqualTo(finalKey);
            assertThat(row.getUploadedByUserId()).isEqualTo(author);
        });

        mvc.perform(get("/api/community/posts/{postId}", postId)
                        .with(IdentityRequests.asUser(author, "STUDENT"))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(1))
                .andExpect(jsonPath("$.attachments[0].id").value(attachmentId.toString()))
                .andExpect(jsonPath("$.attachments[0].filename").value("Main.java"))
                .andExpect(jsonPath("$.attachments[0].file_size").value(2048))
                .andExpect(jsonPath("$.attachments[0].content_type").value(contentType));

        // 6. Verify download URL against real S3 and subsequent deletion
        final UUID peerStudent = UUID.randomUUID();
        final MvcResult downloadResult = mvc.perform(
                        get("/api/community/attachments/{attachmentId}/download-url", attachmentId)
                                .with(IdentityRequests.asUser(peerStudent, "STUDENT"))
                                .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").isNotEmpty())
                .andExpect(jsonPath("$.expires_at").isNotEmpty())
                .andReturn();

        final String downloadUrl = JSON.readTree(downloadResult.getResponse().getContentAsString())
                .get("url").asString();
        final HttpResponse<byte[]> downloaded = HTTP_CLIENT.send(
                HttpRequest.newBuilder().uri(URI.create(downloadUrl)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.body()).isEqualTo(javaPayload);

        mvc.perform(delete("/api/community/attachments/{attachmentId}", attachmentId)
                        .with(IdentityRequests.asUser(author, "STUDENT")))
                .andExpect(status().isNoContent());

        assertThat(attachments.findById(attachmentId)).isEmpty();
        assertThat(storagePort.head(finalKey)).isEmpty();
    }

    @Test
    @DisplayName("Borde 1: archivo de exactamente 5 MB con múltiples puntos en el nombre se sube y promueve en S3")
    void uploadsAndConfirmsExactFiveMegabyteBoundaryFileWithMultipleDots() throws Exception {
        final byte[] fiveMbPayload = new byte[(int) MAX_SIZE_BYTES];
        fiveMbPayload[0] = 'P';
        fiveMbPayload[1] = 'K';
        fiveMbPayload[fiveMbPayload.length - 1] = 'Z';
        final String contentType = "application/zip";
        final String filename = "tp1.entrega.final.v2.zip";

        final MvcResult uploadUrlResult = uploadUrl(author, filename, contentType, fiveMbPayload.length)
                .andExpect(status().isOk())
                .andReturn();

        final JsonNode uploadUrlJson = JSON.readTree(uploadUrlResult.getResponse().getContentAsString());
        final UUID uploadId = UUID.fromString(uploadUrlJson.get("upload_id").asString());
        final String presignedPutUrl = uploadUrlJson.get("upload_url").asString();

        final HttpResponse<Void> putResponse = HTTP_CLIENT.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(presignedPutUrl))
                        .header("Content-Type", contentType)
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(fiveMbPayload))
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(putResponse.statusCode()).isIn(200, 204);

        register(author, uploadId, filename)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value(filename))
                .andExpect(jsonPath("$.file_size").value(MAX_SIZE_BYTES))
                .andExpect(jsonPath("$.content_type").value(contentType));

        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + uploadId;
        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + uploadId;

        assertThat(storagePort.head(pendingKey)).isEmpty();
        assertThat(storagePort.head(finalKey))
                .isPresent()
                .get()
                .satisfies(stored -> assertThat(stored.size()).isEqualTo(MAX_SIZE_BYTES));
    }

    @Test
    @DisplayName("Borde 2: el décimo adjunto se sube y promueve en S3, pero el undécimo se rechaza con 409")
    void allowsTenthAttachmentInS3AndRejectsEleventh() throws Exception {
        for (int i = 0; i < 9; i++) {
            jdbc.update("INSERT INTO post_attachments (id, post_id, filename, file_size, content_type, "
                            + "s3_object_key, uploaded_by_user_id) VALUES (?, ?, ?, 10, 'text/plain', ?, ?)",
                    UUID.randomUUID(), postId, "nota-" + i + ".txt",
                    "attachments/" + cohortId + "/" + postId + "/existing-" + i, author);
        }

        final byte[] tenthBytes = "SELECT 1;".getBytes(StandardCharsets.UTF_8);
        final MvcResult tenthUrlResult = uploadUrl(author, "consulta.sql", "application/sql", tenthBytes.length)
                .andExpect(status().isOk())
                .andReturn();
        final JsonNode tenthJson = JSON.readTree(tenthUrlResult.getResponse().getContentAsString());
        final UUID tenthUploadId = UUID.fromString(tenthJson.get("upload_id").asString());

        final HttpResponse<Void> putResponse = HTTP_CLIENT.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(tenthJson.get("upload_url").asString()))
                        .header("Content-Type", "application/sql")
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(tenthBytes))
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(putResponse.statusCode()).isIn(200, 204);

        register(author, tenthUploadId, "consulta.sql")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filename").value("consulta.sql"));

        assertThat(storagePort.head("pending/" + cohortId + "/" + postId + "/" + tenthUploadId)).isEmpty();
        assertThat(storagePort.head("attachments/" + cohortId + "/" + postId + "/" + tenthUploadId)).isPresent();
        assertThat(attachments.countByPostId(postId)).isEqualTo(10L);

        // 11th attachment is rejected with 409 Conflict
        uploadUrl(author, "extra.sql", "application/sql", 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
        register(author, UUID.randomUUID(), "extra.sql")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));
    }

    @Test
    @DisplayName("Error 1 (CA3): confirmar un upload_id cuyo objeto nunca se subió a pending/ responde 409 "
            + "y no crea objeto en attachments/ ni fila en base de datos")
    void confirmingAnUploadIdNeverUploadedToPendingReturns409AndStoresNothing() throws Exception {
        final MvcResult uploadUrlResult = uploadUrl(author, "Main.java", "text/x-java", 512)
                .andExpect(status().isOk())
                .andReturn();
        final UUID unuploadedId = UUID.fromString(
                JSON.readTree(uploadUrlResult.getResponse().getContentAsString()).get("upload_id").asString());

        // Confirm without executing HTTP PUT to S3
        register(author, unuploadedId, "Main.java")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        assertThat(storagePort.head("pending/" + cohortId + "/" + postId + "/" + unuploadedId)).isEmpty();
        assertThat(storagePort.head("attachments/" + cohortId + "/" + postId + "/" + unuploadedId)).isEmpty();
        assertThat(listKeysWithPrefix("attachments/")).isEmpty();
        assertThat(attachments.findByPostId(postId)).isEmpty();
    }

    @Test
    @DisplayName("Error 2 (CA2): archivo de 6 MB, extensión .exe o usuario no autor se rechazan antes de firmar "
            + "y S3 permanece vacío")
    void rejectsDisallowedTypeOversizedFileOrNonAuthorBeforeSigningAnythingInS3() throws Exception {
        uploadUrl(author, "malware.exe", "application/octet-stream", 1024)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attachment-type-not-allowed"));

        uploadUrl(author, "demasiado-grande.zip", "application/zip", 6L * 1024 * 1024)
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attachment-too-large"));

        uploadUrl(UUID.randomUUID(), "Main.java", "text/x-java", 512)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));

        assertThat(listKeysWithPrefix("pending/")).isEmpty();
        assertThat(listKeysWithPrefix("attachments/")).isEmpty();
        assertThat(attachments.findByPostId(postId)).isEmpty();
    }

    @Test
    @DisplayName("Error 3: si el objeto en pending/ supera los 5 MB al confirmar, se elimina de S3, no se promueve "
            + "a attachments/ y responde 413")
    void deletesPendingObjectFromS3AndReturns413WhenUploadedObjectExceedsFiveMegabytes() throws Exception {
        final UUID oversizedUploadId = UUID.randomUUID();
        final String pendingKey = "pending/" + cohortId + "/" + postId + "/" + oversizedUploadId;
        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + oversizedUploadId;
        final byte[] oversizedBytes = new byte[(int) MAX_SIZE_BYTES + 1];

        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(BUCKET_NAME)
                        .key(pendingKey)
                        .contentType("application/zip")
                        .contentLength((long) oversizedBytes.length)
                        .build(),
                RequestBody.fromBytes(oversizedBytes));
        assertThat(storagePort.head(pendingKey)).isPresent();

        register(author, oversizedUploadId, "exceso.zip")
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attachment-too-large"));

        assertThat(storagePort.head(pendingKey)).isEmpty();
        assertThat(storagePort.head(finalKey)).isEmpty();
        assertThat(attachments.findByPostId(postId)).isEmpty();
    }

    @Test
    @DisplayName("Error 4 / Regresión: confirmar dos veces el mismo upload_id responde 409 en el segundo intento "
            + "y preserva el objeto promovido en attachments/")
    void reconfirmingAlreadyPromotedUploadIdReturns409AndKeepsPromotedObjectIntact() throws Exception {
        final byte[] payload = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        final MvcResult uploadUrlResult = uploadUrl(author, "config.json", "application/json", payload.length)
                .andExpect(status().isOk())
                .andReturn();
        final JsonNode uploadUrlJson = JSON.readTree(uploadUrlResult.getResponse().getContentAsString());
        final UUID uploadId = UUID.fromString(uploadUrlJson.get("upload_id").asString());

        final HttpResponse<Void> putResponse = HTTP_CLIENT.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(uploadUrlJson.get("upload_url").asString()))
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofByteArray(payload))
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(putResponse.statusCode()).isIn(200, 204);

        // First confirmation promotes pending/ -> attachments/
        register(author, uploadId, "config.json")
                .andExpect(status().isCreated());

        // Second confirmation with the same upload_id fails with 409 because pending/ was deleted
        register(author, uploadId, "config.json")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/conflict"));

        final String finalKey = "attachments/" + cohortId + "/" + postId + "/" + uploadId;
        assertThat(storagePort.head("pending/" + cohortId + "/" + postId + "/" + uploadId)).isEmpty();
        assertThat(storagePort.head(finalKey)).isPresent();
        assertThat(attachments.findByPostId(postId)).hasSize(1);
    }

    private ResultActions uploadUrl(final UUID caller, final String filename, final String contentType,
                                    final long size) throws Exception {
        return mvc.perform(post(BASE + "/upload-url", postId)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"filename\":\"" + filename + "\",\"content_type\":\"" + contentType
                        + "\",\"size\":" + size + "}"));
    }

    private ResultActions register(final UUID caller, final UUID uploadId, final String filename)
            throws Exception {
        return mvc.perform(post(BASE, postId)
                .with(IdentityRequests.asUser(caller, "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .content("{\"upload_id\":\"" + uploadId + "\",\"filename\":\"" + filename + "\"}"));
    }

    private void ensureBucketAndCleanObjects() {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(BUCKET_NAME).build());
        } catch (NoSuchBucketException ex) {
            s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET_NAME).build());
        }
        final List<S3Object> existing = s3Client.listObjectsV2(
                ListObjectsV2Request.builder().bucket(BUCKET_NAME).build()).contents();
        for (final S3Object object : existing) {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(BUCKET_NAME)
                    .key(object.key())
                    .build());
        }
    }

    private List<String> listKeysWithPrefix(final String prefix) {
        return s3Client.listObjectsV2(ListObjectsV2Request.builder()
                        .bucket(BUCKET_NAME)
                        .prefix(prefix)
                        .build())
                .contents()
                .stream()
                .map(S3Object::key)
                .toList();
    }

    private static byte[] buildJavaPayload(final int exactLength) {
        final String header = "public class Main {\n    public static void main(String[] args) {\n        // ";
        final String footer = "\n    }\n}\n";
        final StringBuilder builder = new StringBuilder(exactLength);
        builder.append(header);
        while (builder.length() + footer.length() < exactLength) {
            builder.append('x');
        }
        builder.append(footer);
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }
}
