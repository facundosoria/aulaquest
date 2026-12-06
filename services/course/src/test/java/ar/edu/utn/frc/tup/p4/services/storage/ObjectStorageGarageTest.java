package ar.edu.utn.frc.tup.p4.services.storage;

import ar.edu.utn.frc.tup.p4.configs.StorageConfig;
import ar.edu.utn.frc.tup.p4.configs.StorageProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Random;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The storage facade against a REAL Garage, the S3-compatible store used in
 * production: presigned PUT and GET, signed Content-Type and Content-Length,
 * head and delete. A mock cannot tell whether Garage accepts the SDK's
 * signatures, which is the part that breaks in practice. Skipped when Docker
 * is not available.
 */
class ObjectStorageGarageTest {

    /** Bucket created for the test. */
    private static final String BUCKET = "course-files";

    /** Garage image; the same version the platform runs. */
    private static final String IMAGE = "dxflrs/garage:v2.3.0";

    /** Minimal single-node configuration. */
    private static final String CONFIG = """
            metadata_dir="/var/lib/garage/meta"
            data_dir="/var/lib/garage/data"
            db_engine="sqlite"
            replication_factor=1
            rpc_bind_addr="[::]:3901"
            rpc_public_addr="127.0.0.1:3901"
            [s3_api]
            s3_region="garage"
            api_bind_addr="[::]:3900"
            [admin]
            api_bind_addr="[::]:3903"
            """;

    /** Seconds to wait for Garage to report its node id. */
    private static final int NODE_ID_ATTEMPTS = 30;

    /** Seconds to wait for the RPC server, which starts after the node id is available. */
    private static final int RPC_READY_ATTEMPTS = 30;

    /** Seconds before a signed URL stops working; plenty for a test. */
    private static final Duration TTL = Duration.ofMinutes(5);

    /** Throwaway secrets; the container lives for this JVM only. */
    private static GenericContainer<?> garage;

    /** Real client built the way the application builds it. */
    private static S3Client s3;

    /** Real presigner built the way the application builds it. */
    private static S3Presigner presigner;

    /** Service under test. */
    private static ObjectStorageService service;

    /** Plain HTTP client: stands in for the browser. */
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void startGarage() throws IOException, InterruptedException {
        Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(),
                "Docker is not available");
        garage = new GenericContainer<>(IMAGE)
                .withExposedPorts(3900)
                .withEnv("GARAGE_RPC_SECRET",
                        "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5")
                .withEnv("GARAGE_ADMIN_TOKEN", "test-admin-token")
                .withEnv("GARAGE_METRICS_TOKEN", "test-metrics-token")
                .withCopyToContainer(Transferable.of(CONFIG), "/etc/garage.toml")
                .waitingFor(Wait.forListeningPort());
        garage.start();
        String key = provision();
        String endpoint = "http://" + garage.getHost() + ":" + garage.getMappedPort(3900);
        StorageProperties props = new StorageProperties(endpoint, endpoint, "garage", BUCKET,
                field(key, "Key ID:"), field(key, "Secret key:"));
        StorageConfig config = new StorageConfig();
        s3 = config.s3Client(props);
        presigner = config.s3Presigner(props);
        service = new ObjectStorageService(props, s3, presigner);
    }

    @AfterAll
    static void stopGarage() {
        if (presigner != null) {
            presigner.close();
        }
        if (s3 != null) {
            s3.close();
        }
        if (garage != null) {
            garage.stop();
        }
    }

    @Test
    void uploadsAPdfThroughASignedUrlAndReadsTheSameBytesBack() throws Exception {
        byte[] pdf = bytes(150_000, 1);
        String key = "documents/" + UUID.randomUUID() + ".pdf";

        PresignedUpload ticket = service.presignUpload(key, "application/pdf", pdf.length, TTL);
        assertThat(put(ticket.url(), "application/pdf", pdf).statusCode()).isEqualTo(200);

        assertThat(service.head(key)).contains(new StoredObject(pdf.length, "application/pdf"));
        HttpResponse<byte[]> read = http.send(
                HttpRequest.newBuilder(URI.create(service.presignDownload(key, "informe.pdf", TTL))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(read.body()).isEqualTo(pdf);
        assertThat(read.headers().firstValue("Content-Disposition"))
                .contains("attachment; filename=\"informe.pdf\"");
    }

    @Test
    void anInlineLinkShowsThePdfInThePageInsteadOfDownloadingIt() throws Exception {
        byte[] pdf = bytes(2_000, 4);
        String key = "documents/" + UUID.randomUUID() + ".pdf";
        service.put(key, pdf, "application/pdf");

        HttpResponse<byte[]> read = http.send(
                HttpRequest.newBuilder(URI.create(service.presignDownload(key, "informe.pdf", true, TTL)))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());

        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(read.headers().firstValue("Content-Disposition"))
                .contains("inline; filename=\"informe.pdf\"");
        assertThat(read.headers().firstValue("Content-Type")).contains("application/pdf");
    }

    @Test
    void servesARangeSoAVideoCanBeSought() throws Exception {
        byte[] video = bytes(100_000, 2);
        String key = "videos/" + UUID.randomUUID() + ".mp4";
        service.put(key, video, "video/mp4");

        HttpResponse<byte[]> part = http.send(
                HttpRequest.newBuilder(URI.create(service.presignDownload(key, null, TTL)))
                        .header("Range", "bytes=10-19").GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());

        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.body()).hasSize(10).isEqualTo(java.util.Arrays.copyOfRange(video, 10, 20));
    }

    @Test
    void storesBytesTheServerProducedAndDeletesThem() {
        String key = "exports/" + UUID.randomUUID() + ".csv";

        service.put(key, "a,b\n1,2\n".getBytes(java.nio.charset.StandardCharsets.UTF_8), "text/csv");
        assertThat(service.head(key)).contains(new StoredObject(8, "text/csv"));

        service.delete(key);
        assertThat(service.head(key)).isEmpty();
        // Deleting what is already gone is not an error.
        service.delete(key);
    }

    @Test
    void readsACachedFileBackAndDeletesAWholeFolderOfThem() {
        String folder = "repositories/utn/tp/" + UUID.randomUUID() + "/";
        byte[] readme = "# Hola".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        service.put(folder + "README.md", readme, "application/octet-stream");
        service.put(folder + "src/Main.java", new byte[] {1}, "application/octet-stream");
        String neighbour = "repositories/utn/tp/" + UUID.randomUUID() + "/README.md";
        service.put(neighbour, new byte[] {2}, "application/octet-stream");

        assertThat(service.read(folder + "README.md")).hasValueSatisfying(bytes -> assertThat(bytes).isEqualTo(readme));
        assertThat(service.read(folder + "missing.md")).isEmpty();

        service.deletePrefix(folder);

        assertThat(service.read(folder + "README.md")).isEmpty();
        assertThat(service.read(folder + "src/Main.java")).isEmpty();
        assertThat(service.read(neighbour)).isPresent();
    }

    @Test
    void headOfAnObjectThatWasNeverUploadedIsEmpty() {
        assertThat(service.head("documents/" + UUID.randomUUID() + ".pdf")).isEmpty();
    }

    @Test
    void aPutWithADifferentContentTypeThanTheSignedOneIsRejected() throws Exception {
        PresignedUpload ticket = service.presignUpload("documents/" + UUID.randomUUID() + ".pdf",
                "application/pdf", 100, TTL);

        HttpResponse<String> response = put(ticket.url(), "text/html", bytes(100, 3));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(service.head(ticket.key())).isEmpty();
    }

    @Test
    void aPutWithADifferentSizeThanTheSignedOneIsRejected() throws Exception {
        PresignedUpload ticket = service.presignUpload("documents/" + UUID.randomUUID() + ".pdf",
                "application/pdf", 100, TTL);

        HttpResponse<String> response = put(ticket.url(), "application/pdf", bytes(200, 3));

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(service.head(ticket.key())).isEmpty();
    }

    @Test
    void anExpiredUrlIsRejected() throws Exception {
        PresignedUpload ticket = service.presignUpload("documents/" + UUID.randomUUID() + ".pdf",
                "application/pdf", 100, Duration.ofSeconds(1));
        Thread.sleep(2500);

        // Garage answers 400 (expired token) here, not 403 as for a bad signature.
        assertThat(put(ticket.url(), "application/pdf", bytes(100, 3)).statusCode()).isEqualTo(400);
        assertThat(service.head(ticket.key())).isEmpty();
    }

    @Test
    void fingerprintsAStoredObjectWithItsSha256() throws Exception {
        String key = "documents/" + UUID.randomUUID() + ".pdf";
        byte[] pdf = bytes(70_000, 9);
        service.put(key, pdf, "application/pdf");

        String expected = java.util.HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(pdf));
        assertThat(service.sha256(key)).isEqualTo(expected).hasSize(64);
    }

    @Test
    void fingerprintingAnObjectThatIsNotThereAnswers503() {
        assertThatThrownBy(() -> service.sha256("documents/" + UUID.randomUUID() + ".pdf"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void answers503WhenGarageIsUnreachable() {
        StorageProperties dead = new StorageProperties("http://localhost:1", "http://localhost:1",
                "garage", BUCKET, "ak", "sk");
        ObjectStorageService down = new ObjectStorageService(dead, new StorageConfig().s3Client(dead),
                presigner);

        assertThatThrownBy(() -> down.head("documents/x.pdf")).isInstanceOfSatisfying(
                ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    private HttpResponse<String> put(String url, String contentType, byte[] body)
            throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    // Layout, bucket and key, the same steps an operator runs once on the server.
    private static String provision() throws IOException, InterruptedException {
        String nodeId = null;
        for (int attempt = 0; nodeId == null && attempt < NODE_ID_ATTEMPTS; attempt++) {
            ExecResult out = garage.execInContainer("/garage", "node", "id", "-q");
            if (out.getExitCode() == 0 && out.getStdout().contains("@")) {
                nodeId = out.getStdout().trim().split("@")[0];
            } else {
                Thread.sleep(1000);
            }
        }
        if (nodeId == null) {
            throw new IllegalStateException("Garage did not report its node id");
        }
        awaitRpcReady();
        garage("layout", "assign", "-z", "tpi", "-c", "1G", nodeId);
        garage("layout", "apply", "--version", "1");
        garage("bucket", "create", BUCKET);
        String key = garage("key", "create", "course-service");
        garage("bucket", "allow", "--read", "--write", BUCKET, "--key", "course-service");
        return key;
    }

    // The node id is read locally; status proves the RPC server actually answers.
    private static void awaitRpcReady() throws IOException, InterruptedException {
        boolean ready = false;
        for (int attempt = 0; !ready && attempt < RPC_READY_ATTEMPTS; attempt++) {
            ready = garage.execInContainer("/garage", "status").getExitCode() == 0;
            if (!ready) {
                Thread.sleep(1000);
            }
        }
        if (!ready) {
            throw new IllegalStateException("Garage RPC was not ready");
        }
    }

    private static String garage(String... args) throws IOException, InterruptedException {
        String[] command = new String[args.length + 1];
        command[0] = "/garage";
        System.arraycopy(args, 0, command, 1, args.length);
        ExecResult result = garage.execInContainer(command);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException("garage " + String.join(" ", args) + " failed: "
                    + result.getStderr());
        }
        return result.getStdout();
    }

    private static String field(String output, String label) {
        for (String line : output.split("\\R")) {
            if (line.trim().startsWith(label)) {
                return line.substring(line.indexOf(':') + 1).trim();
            }
        }
        throw new IllegalStateException("Garage output has no '" + label + "'");
    }

    private static byte[] bytes(int size, long seed) {
        byte[] data = new byte[size];
        new Random(seed).nextBytes(data);
        return data;
    }
}
