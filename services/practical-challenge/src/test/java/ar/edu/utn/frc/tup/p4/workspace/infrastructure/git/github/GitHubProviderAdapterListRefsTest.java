package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full branch map through the documented paginated branches endpoint, mapping
 * {@code name} and {@code commit.sha} to full {@code refs/heads/*} names.
 */
class GitHubProviderAdapterListRefsTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "Acme/challenge-template";
    private static final long INSTALLATION_ID = 4242L;

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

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
    void readsEveryDocumentedPageAndReturnsTheCompleteRefMap() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/branches?per_page=100&page=1"))
                .willReturn(okJson(branches(0, 100))));
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/branches?per_page=100&page=2"))
                .willReturn(okJson(branches(100, 101))));

        List<GitBranchRef> refs = adapter.listBranchRefs(config(), REPOSITORY);

        assertThat(refs).hasSize(101);
        assertThat(refs).contains(new GitBranchRef("refs/heads/branch-100",
                "a".repeat(36) + String.format("%04x", 100)));
        assertThat(refs).extracting(GitBranchRef::refName).allMatch(name -> name.startsWith("refs/heads/"));
    }

    private static String branches(int from, int to) {
        return IntStream.range(from, to).mapToObj(index -> "{\"name\":\"branch-" + index
                        + "\",\"commit\":{\"sha\":\"" + "a".repeat(36)
                        + String.format("%04x", index) + "\"}}")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static GitCourseConfig config() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }
}
