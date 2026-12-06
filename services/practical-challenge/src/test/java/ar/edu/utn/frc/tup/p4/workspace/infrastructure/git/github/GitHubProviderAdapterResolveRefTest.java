package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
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
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reads of {@code resolveRef}, which the template snapshot uses to learn the
 * commit and the tree of the base template it is about to read.
 */
class GitHubProviderAdapterResolveRefTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "Acme/base-template";
    private static final long INSTALLATION_ID = 4242L;
    private static final String SHA = "a".repeat(40);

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
    void aBranchResolvesToItsHeadCommitAndTheTreeOfThatCommit() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/ref/heads/main"))
                .willReturn(okJson("{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"" + SHA + "\"}}")));
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/commits/" + SHA))
                .willReturn(okJson("{\"sha\":\"" + SHA + "\",\"tree\":{\"sha\":\"tree-1\"}}")));

        ResolvedGitRef resolved = adapter.resolveRef(config(), REPOSITORY, "main");

        assertThat(resolved).isEqualTo(new ResolvedGitRef(SHA, "tree-1"));
    }

    @Test
    void aFullCommitShaIsUsedAsIsWithoutReadingTheBranchHead() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/commits/" + SHA))
                .willReturn(okJson("{\"sha\":\"" + SHA + "\",\"tree\":{\"sha\":\"tree-2\"}}")));

        ResolvedGitRef resolved = adapter.resolveRef(config(), REPOSITORY, SHA);

        assertThat(resolved).isEqualTo(new ResolvedGitRef(SHA, "tree-2"));
        wireMock.verify(0, getRequestedFor(urlEqualTo("/repos/" + REPOSITORY + "/git/ref/heads/" + SHA)));
    }

    @Test
    void aMissingBranchIsReportedAsNotFound() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/ref/heads/gone")).willReturn(notFound()));

        assertThatThrownBy(() -> adapter.resolveRef(config(), REPOSITORY, "gone"))
                .isInstanceOf(ProviderNotFoundException.class);
    }

    @Test
    void aCommitWithoutTreeIsAProviderFailure() {
        wireMock.stubFor(get(urlEqualTo("/repos/" + REPOSITORY + "/git/commits/" + SHA)).willReturn(okJson("{}")));

        assertThatThrownBy(() -> adapter.resolveRef(config(), REPOSITORY, SHA))
                .isInstanceOf(ProviderClientException.class);
    }

    private static GitCourseConfig config() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }
}
