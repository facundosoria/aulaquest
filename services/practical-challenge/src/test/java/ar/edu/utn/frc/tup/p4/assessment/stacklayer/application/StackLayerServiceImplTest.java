package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerEntry;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure.StackLayerProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StackLayerServiceImplTest {

    private static final UUID SESSION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final String ATTEMPT_ID = "attempt-1";
    private static final String VALID_SHA = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final String OTHER_SHA = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";

    @TempDir
    Path tempDir;

    private SessionStore sessionStore;
    private AttemptJpaRepository attempts;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void setUp() {
        sessionStore = mock(SessionStore.class);
        attempts = mock(AttemptJpaRepository.class);
        AssessmentSessionEntity session = AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .attemptId(ATTEMPT_ID)
                .build();
        when(sessionStore.findById(SESSION_ID)).thenReturn(Optional.of(session));
    }

    @Test
    void returnsEmptyWhenFeatureOff() {
        StackLayerProperties properties = new StackLayerProperties(null, 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        assertThat(service.getManifest(SESSION_ID, ATTEMPT_ID, "aarch64")).isEmpty();
        assertThat(service.getBlob(SESSION_ID, ATTEMPT_ID, VALID_SHA)).isEmpty();
        verifyNoInteractions(sessionStore);
    }

    @Test
    void returnsEmptyWhenSessionDoesNotMatchAttempt() {
        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        assertThat(service.getManifest(SESSION_ID, "wrong-attempt", "aarch64")).isEmpty();
        assertThat(service.getBlob(SESSION_ID, "wrong-attempt", VALID_SHA)).isEmpty();
    }

    @Test
    void returnsManifestBytesWhenPresent() throws Exception {
        Path manifestsDir = tempDir.resolve("manifests");
        Files.createDirectories(manifestsDir);
        String manifestJson = "{\"schema\":1,\"stackId\":\"test\",\"version\":\"1.0\",\"arch\":\"aarch64\","
                + "\"layer\":{\"sha256\":\"" + VALID_SHA + "\",\"size\":100},\"images\":[],\"keyId\":\"dev-only\","
                + "\"signature\":\"sig\"}";
        Files.writeString(manifestsDir.resolve("aarch64.json"), manifestJson);

        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        Optional<byte[]> result = service.getManifest(SESSION_ID, ATTEMPT_ID, "aarch64");
        assertThat(result).isPresent();
        assertThat(new String(result.get())).isEqualTo(manifestJson);
    }

    @Test
    void returnsEmptyWhenManifestArchUnknownOrFileAbsent() {
        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        assertThat(service.getManifest(SESSION_ID, ATTEMPT_ID, "unknown-arch")).isEmpty();
    }

    @Test
    void returnsBlobWhenShaMatchesStoredManifest() throws Exception {
        Path manifestsDir = tempDir.resolve("manifests");
        Files.createDirectories(manifestsDir);
        String manifestJson = "{\"schema\":1,\"stackId\":\"test\",\"version\":\"1.0\",\"arch\":\"aarch64\","
                + "\"layer\":{\"sha256\":\"" + VALID_SHA + "\",\"size\":5},\"images\":[],\"keyId\":\"dev-only\","
                + "\"signature\":\"sig\"}";
        Files.writeString(manifestsDir.resolve("aarch64.json"), manifestJson);

        Path blobsDir = tempDir.resolve("blobs");
        Files.createDirectories(blobsDir);
        byte[] blobBytes = new byte[]{1, 2, 3, 4, 5};
        Files.write(blobsDir.resolve(VALID_SHA), blobBytes);

        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        Optional<StackLayerBlob> result = service.getBlob(SESSION_ID, ATTEMPT_ID, VALID_SHA);
        assertThat(result).isPresent();
        assertThat(result.get().contentLength()).isEqualTo(5L);
        try (InputStream in = result.get().resource().getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(blobBytes);
        }
    }

    @Test
    void returnsEmptyWhenBlobShaNotNamedInAnyManifest() throws Exception {
        Path manifestsDir = tempDir.resolve("manifests");
        Files.createDirectories(manifestsDir);
        String otherSha = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String manifestJson = "{\"schema\":1,\"stackId\":\"test\",\"version\":\"1.0\",\"arch\":\"aarch64\","
                + "\"layer\":{\"sha256\":\"" + otherSha + "\",\"size\":5},\"images\":[],\"keyId\":\"dev-only\","
                + "\"signature\":\"sig\"}";
        Files.writeString(manifestsDir.resolve("aarch64.json"), manifestJson);

        Path blobsDir = tempDir.resolve("blobs");
        Files.createDirectories(blobsDir);
        Files.write(blobsDir.resolve(VALID_SHA), new byte[]{1, 2, 3});

        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L);
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        assertThat(service.getBlob(SESSION_ID, ATTEMPT_ID, VALID_SHA)).isEmpty();
    }

    @Test
    void returnsEmptyWhenBlobExceedsMaxBytes() throws Exception {
        Path manifestsDir = tempDir.resolve("manifests");
        Files.createDirectories(manifestsDir);
        String manifestJson = "{\"schema\":1,\"stackId\":\"test\",\"version\":\"1.0\",\"arch\":\"aarch64\","
                + "\"layer\":{\"sha256\":\"" + VALID_SHA + "\",\"size\":10},\"images\":[],\"keyId\":\"dev-only\","
                + "\"signature\":\"sig\"}";
        Files.writeString(manifestsDir.resolve("aarch64.json"), manifestJson);

        Path blobsDir = tempDir.resolve("blobs");
        Files.createDirectories(blobsDir);
        Files.write(blobsDir.resolve(VALID_SHA), new byte[10]);

        StackLayerProperties properties = new StackLayerProperties(tempDir.toString(), 5L, 1073741824L); // max 5 bytes
        StackLayerServiceImpl service = new StackLayerServiceImpl(properties, sessionStore, jsonMapper, attempts);

        assertThat(service.getBlob(SESSION_ID, ATTEMPT_ID, VALID_SHA)).isEmpty();
    }

    private static String manifest(String arch, String sha) {
        return "{\"schema\":2,\"arch\":\"" + arch + "\",\"layer\":{\"sha256\":\"" + sha
                + "\",\"size\":100},\"keyId\":\"k\",\"signature\":\"sig\"}";
    }

    private StackLayerServiceImpl serviceWithSnapshot(String snapshot) {
        AssessmentSessionEntity session = AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .attemptId(ATTEMPT_ID)
                .stackSnapshot(snapshot)
                .build();
        when(sessionStore.findById(SESSION_ID)).thenReturn(Optional.of(session));
        return new StackLayerServiceImpl(new StackLayerProperties(tempDir.toString(), 1024L, 1073741824L), sessionStore,
                jsonMapper, attempts);
    }

    @Test
    void listsTheLegacyMavenManifestForASessionWithoutSnapshot() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests"));
        Files.writeString(tempDir.resolve("manifests/aarch64.json"), manifest("aarch64", VALID_SHA));

        List<StackLayerEntry> layers = serviceWithSnapshot(null)
                .getManifests(SESSION_ID, ATTEMPT_ID, "aarch64").orElseThrow();

        assertThat(layers).extracting(StackLayerEntry::family).containsExactly("maven");
        assertThat(new String(layers.get(0).manifest())).isEqualTo(manifest("aarch64", VALID_SHA));
    }

    @Test
    void listsOneManifestPerToolchainOfTheSnapshotInOrder() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/maven"));
        Files.createDirectories(tempDir.resolve("manifests/node"));
        Files.writeString(tempDir.resolve("manifests/maven/x86_64.json"), manifest("x86_64", VALID_SHA));
        Files.writeString(tempDir.resolve("manifests/node/x86_64.json"), manifest("x86_64", OTHER_SHA));

        List<StackLayerEntry> layers = serviceWithSnapshot(
                "{\"toolchains\":[{\"alias\":\"maven\"},{\"alias\":\"node\"},{\"alias\":\"maven\"}]}")
                .getManifests(SESSION_ID, ATTEMPT_ID, "x86_64").orElseThrow();

        assertThat(layers).extracting(StackLayerEntry::family).containsExactly("maven", "node");
        assertThat(new String(layers.get(1).manifest())).contains(OTHER_SHA);
    }

    @Test
    void refusesWhenAToolchainOfTheSnapshotHasNoLayerForTheArch() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/node"));
        Files.writeString(tempDir.resolve("manifests/node/aarch64.json"), manifest("aarch64", VALID_SHA));
        StackLayerServiceImpl service = serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"node\"}]}");

        assertThatThrownBy(() -> service.getManifests(SESSION_ID, ATTEMPT_ID, "x86_64"))
                .isInstanceOf(StackLayerUnavailableException.class)
                .hasMessageContaining("node")
                .hasMessageContaining("x86_64");
    }

    @Test
    void listsNothingWhenTheSessionDoesNotMatchOrTheFeatureIsOff() {
        StackLayerServiceImpl service = serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"node\"}]}");
        StackLayerServiceImpl off = new StackLayerServiceImpl(new StackLayerProperties(null, 1024L, 1073741824L), sessionStore,
                jsonMapper, attempts);

        assertThat(service.getManifests(SESSION_ID, "wrong-attempt", "aarch64")).isEmpty();
        assertThat(service.getManifests(SESSION_ID, ATTEMPT_ID, "../etc")).isEmpty();
        assertThat(off.getManifests(SESSION_ID, ATTEMPT_ID, "aarch64")).isEmpty();
    }

    @Test
    void servesABlobOnlyToASessionWhoseToolchainNamesIt() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/node"));
        Files.createDirectories(tempDir.resolve("blobs"));
        Files.writeString(tempDir.resolve("manifests/node/aarch64.json"), manifest("aarch64", OTHER_SHA));
        Files.write(tempDir.resolve("blobs/" + OTHER_SHA), new byte[] {1, 2, 3});

        assertThat(serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"node\"}]}")
                .getBlob(SESSION_ID, ATTEMPT_ID, OTHER_SHA)).isPresent();
        assertThat(serviceWithSnapshot(null).getBlob(SESSION_ID, ATTEMPT_ID, OTHER_SHA)).isEmpty();
    }

    @Test
    void servesTheBlobOfAManifestWrittenByTheLayerBuilder() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/maven"));
        Files.createDirectories(tempDir.resolve("blobs"));
        String built = "{\"schemaVersion\":2,\"stackId\":\"maven-abc\",\"arch\":\"aarch64\",\"family\":\"maven\","
                + "\"toolchainImage\":\"maven:3.9@sha256:abc\",\"templates\":[{\"kind\":\"java\","
                + "\"repository\":\"file:///repo.git\",\"commit\":\"c3da5dbb\"}],"
                + "\"layer\":{\"sha256\":\"" + OTHER_SHA + "\",\"size\":3},\"keyId\":\"k\",\"signature\":\"sig\"}";
        Files.writeString(tempDir.resolve("manifests/maven/aarch64.json"), built);
        Files.write(tempDir.resolve("blobs/" + OTHER_SHA), new byte[] {1, 2, 3});

        assertThat(serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"maven\"}]}")
                .getBlob(SESSION_ID, ATTEMPT_ID, OTHER_SHA)).isPresent();
    }

    private void attemptOfChallenge(String challengeId) {
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn(challengeId);
        AttemptEntity attempt = mock(AttemptEntity.class);
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(attempts.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    @Test
    void prefersTheChallengeOwnLayerOverTheBaseOne() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/maven"));
        Files.createDirectories(tempDir.resolve("challenges/ch-1/manifests/maven"));
        Files.writeString(tempDir.resolve("manifests/maven/aarch64.json"), manifest("aarch64", VALID_SHA));
        Files.writeString(tempDir.resolve("challenges/ch-1/manifests/maven/aarch64.json"), manifest("aarch64", OTHER_SHA));
        attemptOfChallenge("ch-1");

        List<StackLayerEntry> layers = serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"maven\"}]}")
                .getManifests(SESSION_ID, ATTEMPT_ID, "aarch64").orElseThrow();

        assertThat(new String(layers.get(0).manifest())).contains(OTHER_SHA);
    }

    @Test
    void fallsBackToTheBaseLayerAndNeverServesAnotherChallengesBlob() throws Exception {
        Files.createDirectories(tempDir.resolve("manifests/maven"));
        Files.createDirectories(tempDir.resolve("challenges/ch-2/manifests/maven"));
        Files.createDirectories(tempDir.resolve("blobs"));
        Files.writeString(tempDir.resolve("manifests/maven/aarch64.json"), manifest("aarch64", VALID_SHA));
        Files.writeString(tempDir.resolve("challenges/ch-2/manifests/maven/aarch64.json"), manifest("aarch64", OTHER_SHA));
        Files.write(tempDir.resolve("blobs/" + OTHER_SHA), new byte[] {1, 2, 3});
        attemptOfChallenge("ch-1");
        StackLayerServiceImpl service = serviceWithSnapshot("{\"toolchains\":[{\"alias\":\"maven\"}]}");

        List<StackLayerEntry> layers = service.getManifests(SESSION_ID, ATTEMPT_ID, "aarch64").orElseThrow();

        assertThat(new String(layers.get(0).manifest())).contains(VALID_SHA);
        assertThat(service.getBlob(SESSION_ID, ATTEMPT_ID, OTHER_SHA)).isEmpty();
    }
}
