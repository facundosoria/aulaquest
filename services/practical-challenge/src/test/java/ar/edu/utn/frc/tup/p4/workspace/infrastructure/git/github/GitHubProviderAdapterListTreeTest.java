package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitTreeTruncatedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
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
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The tree listing and the bounded blob reads of the static template validation, against recorded GitHub answers:
 * a normal tree, a symbolic link and a submodule with their modes, a listing the provider cut, and a blob larger
 * than the bound.
 */
class GitHubProviderAdapterListTreeTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "Acme/template";
    private static final long INSTALLATION_ID = 4242L;
    private static final String SHA = "c".repeat(40);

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
    }

    @Test
    void listsFilesWithTheirModeSizeAndObjectIdAndLeavesDirectoriesOut() {
        stubTree("{\"sha\":\"root\",\"truncated\":false,\"tree\":["
                + "{\"path\":\"src\",\"mode\":\"040000\",\"type\":\"tree\",\"sha\":\"t1\"},"
                + "{\"path\":\"src/Main.java\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"b1\",\"size\":12},"
                + "{\"path\":\"run.sh\",\"mode\":\"100755\",\"type\":\"blob\",\"sha\":\"b2\",\"size\":7},"
                + "{\"path\":\"link\",\"mode\":\"120000\",\"type\":\"blob\",\"sha\":\"b3\",\"size\":9},"
                + "{\"path\":\"vendor/lib\",\"mode\":\"160000\",\"type\":\"commit\",\"sha\":\"c1\"}]}");

        List<GitTreeEntry> entries = adapter.listTree(config(), REPOSITORY, SHA);

        assertThat(entries).extracting(GitTreeEntry::path).containsExactly("src/Main.java", "run.sh", "link",
                "vendor/lib");
        assertThat(entries.get(0)).isEqualTo(new GitTreeEntry("src/Main.java", "100644", "blob", 12L, "b1"));
        assertThat(entries.get(2).isSymlink()).isTrue();
        assertThat(entries.get(3).isSubmodule()).isTrue();
        assertThat(entries.get(3).sizeBytes()).isNull();
        assertThat(entries).filteredOn(GitTreeEntry::isRegularFile).extracting(GitTreeEntry::path)
                .containsExactly("src/Main.java", "run.sh");
    }

    @Test
    void aTruncatedListingIsRefusedNeverReturnedPartial() {
        stubTree("{\"sha\":\"root\",\"truncated\":true,\"tree\":["
                + "{\"path\":\"a.txt\",\"mode\":\"100644\",\"type\":\"blob\",\"sha\":\"b1\",\"size\":1}]}");

        assertThatThrownBy(() -> adapter.listTree(config(), REPOSITORY, SHA))
                .isInstanceOf(GitTreeTruncatedException.class)
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
    }

    @Test
    void aBranchNameIsNotAnImmutableCommitAndIsRefusedWithoutAnyRequest() {
        assertThatThrownBy(() -> adapter.listTree(config(), REPOSITORY, "main"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);

        wireMock.verify(0, getRequestedFor(urlEqualTo("/repos/" + REPOSITORY + "/git/trees/main?recursive=1")));
    }

    @Test
    void readsOnlyTheBlobsThatFitTheBoundAndKeepsTheRawBytes() {
        byte[] small = {'o', 'k', 0, (byte) 0xFF};
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/blobs/b1")).willReturn(okJson(
                "{\"encoding\":\"base64\",\"content\":\"" + Base64.getEncoder().encodeToString(small) + "\"}")));
        GitTreeEntry fits = new GitTreeEntry("small.bin", "100644", "blob", (long) small.length, "b1");
        GitTreeEntry tooBig = new GitTreeEntry("big.bin", "100644", "blob", 5_000L, "b2");
        GitTreeEntry link = new GitTreeEntry("link", "120000", "blob", 3L, "b3");

        Map<String, byte[]> read = adapter.readBlobs(config(), REPOSITORY, SHA, List.of(fits, tooBig, link), 1_000);

        assertThat(read).containsOnlyKeys("small.bin");
        assertThat(read.get("small.bin")).containsExactly(small);
        wireMock.verify(0, getRequestedFor(urlEqualTo("/repos/" + REPOSITORY + "/git/blobs/b2")));
        wireMock.verify(0, getRequestedFor(urlEqualTo("/repos/" + REPOSITORY + "/git/blobs/b3")));
    }

    @Test
    void textBlobsKeepTheirUtf8Bytes() {
        String text = "café";
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/blobs/b1")).willReturn(okJson(
                "{\"encoding\":\"base64\",\"content\":\""
                        + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)) + "\"}")));

        Map<String, byte[]> read = adapter.readBlobs(config(), REPOSITORY, SHA,
                List.of(new GitTreeEntry("a.txt", "100644", "blob", 5L, "b1")), 100);

        assertThat(new String(read.get("a.txt"), StandardCharsets.UTF_8)).isEqualTo(text);
    }

    private static void stubTree(String body) {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/trees/" + SHA + "?recursive=1"))
                .willReturn(okJson(body)));
    }

    private static GitCourseConfig config() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }
}
