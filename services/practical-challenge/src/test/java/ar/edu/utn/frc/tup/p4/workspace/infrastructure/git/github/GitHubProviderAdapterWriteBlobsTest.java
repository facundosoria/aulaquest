package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The write path of a template save: the blobs of a commit are created concurrently instead of one call after the
 * other, and the blobs it created are already known to the readback and to the validation that follow.
 */
class GitHubProviderAdapterWriteBlobsTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "Acme/template";
    private static final String REPO_URL = "/repos/" + REPOSITORY;
    private static final long INSTALLATION_ID = 4242L;
    private static final int FILES = 12;
    private static final int BLOB_DELAY_MS = 250;

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private static String privateKeyPem;

    private GitHubProviderAdapter adapter;

    @BeforeAll
    static void generatesTheAppKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        privateKeyPem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
    }

    @BeforeEach
    void buildsTheAdapter() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(5000);
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        properties.getGithub().setAppId("123456");
        properties.getGithub().setPrivateKeyRef("test:app-key");
        properties.getGithub().setOrganization(ORGANIZATION);
        SecretStore secretStore = reference -> Optional.of(privateKeyPem);
        GitHubInstallationTokenProvider tokenProvider = new GitHubInstallationTokenProvider(
                RestClient.builder(), properties, new GitCredentialResolver(secretStore));
        adapter = new GitHubProviderAdapter(RestClient.builder(), properties, tokenProvider);
        wireMock.stubFor(get(urlEqualTo("/app/installations")).willReturn(okJson(
                "[{\"id\":" + INSTALLATION_ID + ",\"account\":{\"login\":\"" + ORGANIZATION + "\"}}]")));
        wireMock.stubFor(post(urlEqualTo("/app/installations/" + INSTALLATION_ID + "/access_tokens"))
                .willReturn(okJson("{\"token\":\"ghs_token\",\"expires_at\":\"" + Instant.now().plusSeconds(3600)
                        + "\"}")));
        wireMock.stubFor(get(urlEqualTo(REPO_URL + "/git/ref/heads/main")).willReturn(okJson(
                "{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"head-1\"}}")));
        wireMock.stubFor(get(urlEqualTo(REPO_URL + "/git/commits/head-1")).willReturn(okJson(
                "{\"sha\":\"head-1\",\"tree\":{\"sha\":\"tree-1\"}}")));
        wireMock.stubFor(post(urlEqualTo(REPO_URL + "/git/trees")).willReturn(okJson("{\"sha\":\"tree-2\"}")));
        wireMock.stubFor(post(urlEqualTo(REPO_URL + "/git/commits")).willReturn(okJson(
                "{\"sha\":\"commit-2\",\"tree\":{\"sha\":\"tree-2\"}}")));
    }

    @Test
    void theBlobsOfACommitAreCreatedConcurrentlyNotOneAfterTheOther() {
        wireMock.stubFor(post(urlEqualTo(REPO_URL + "/git/blobs")).willReturn(aResponse()
                .withFixedDelay(BLOB_DELAY_MS).withHeader("Content-Type", "application/json")
                .withBody("{\"sha\":\"blob-1\"}")));
        List<WorkspaceFile> files = new ArrayList<>();
        for (int i = 0; i < FILES; i++) {
            files.add(new WorkspaceFile("src/File" + i + ".java", "class File" + i + " {}"));
        }

        long started = System.nanoTime();
        adapter.prepareCommit(config(), REPOSITORY, "main",
                new CommitCommand("main", "save", "prof", "prof@example.test", files, List.of()));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;

        wireMock.verify(FILES, postRequestedFor(urlEqualTo(REPO_URL + "/git/blobs")));
        // Sequential creation takes FILES * BLOB_DELAY_MS = 3000 ms; the pool of six does it in about two waves.
        assertThat(elapsedMs).isLessThan((long) FILES * BLOB_DELAY_MS * 2 / 3);
    }

    @Test
    void aBlobTheCommitCreatedIsNotReadBackFromTheProvider() {
        wireMock.stubFor(post(urlEqualTo(REPO_URL + "/git/blobs")).willReturn(okJson("{\"sha\":\"blob-new\"}")));

        adapter.prepareCommit(config(), REPOSITORY, "main", new CommitCommand("main", "save", "prof",
                "prof@example.test", List.of(new WorkspaceFile("a.txt", "café")), List.of()));
        Map<String, byte[]> read = adapter.readBlobs(config(), REPOSITORY, "c".repeat(40),
                List.of(new GitTreeEntry("a.txt", "100644", "blob", 5L, "blob-new")), 100);

        assertThat(new String(read.get("a.txt"), StandardCharsets.UTF_8)).isEqualTo("café");
        wireMock.verify(0, getRequestedFor(urlEqualTo(REPO_URL + "/git/blobs/blob-new")));
    }

    @Test
    void theValidationReadsAnUnchangedBlobOnlyOnce() {
        wireMock.stubFor(get(urlEqualTo(REPO_URL + "/git/blobs/b1")).willReturn(okJson(
                "{\"encoding\":\"base64\",\"content\":\""
                        + Base64.getEncoder().encodeToString("same".getBytes(StandardCharsets.UTF_8)) + "\"}")));
        List<GitTreeEntry> entries = List.of(new GitTreeEntry("a.txt", "100644", "blob", 4L, "b1"));

        adapter.readBlobs(config(), REPOSITORY, "c".repeat(40), entries, 100);
        Map<String, byte[]> again = adapter.readBlobs(config(), REPOSITORY, "d".repeat(40), entries, 100);

        assertThat(again.get("a.txt")).containsExactly("same".getBytes(StandardCharsets.UTF_8));
        wireMock.verify(1, getRequestedFor(urlEqualTo(REPO_URL + "/git/blobs/b1")));
    }

    @Test
    void aCallerThatMutatesTheBytesItReadDoesNotChangeWhatTheCacheServesNext() {
        wireMock.stubFor(get(urlEqualTo(REPO_URL + "/git/blobs/b2")).willReturn(okJson(
                "{\"encoding\":\"base64\",\"content\":\""
                        + Base64.getEncoder().encodeToString("pristine".getBytes(StandardCharsets.UTF_8)) + "\"}")));
        List<GitTreeEntry> entries = List.of(new GitTreeEntry("a.txt", "100644", "blob", 8L, "b2"));

        byte[] first = adapter.readBlobs(config(), REPOSITORY, "c".repeat(40), entries, 100).get("a.txt");
        java.util.Arrays.fill(first, (byte) 'x');
        byte[] second = adapter.readBlobs(config(), REPOSITORY, "d".repeat(40), entries, 100).get("a.txt");
        java.util.Arrays.fill(second, (byte) 'y');
        byte[] third = adapter.readBlobs(config(), REPOSITORY, "e".repeat(40), entries, 100).get("a.txt");

        assertThat(third).containsExactly("pristine".getBytes(StandardCharsets.UTF_8));
        wireMock.verify(1, getRequestedFor(urlEqualTo(REPO_URL + "/git/blobs/b2")));
    }

    private static GitCourseConfig config() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }
}
