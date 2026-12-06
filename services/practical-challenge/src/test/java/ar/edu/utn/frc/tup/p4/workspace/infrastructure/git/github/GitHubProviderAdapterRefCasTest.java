package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitCredentialResolver;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.SecretStore;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exact compare-and-swap semantics of the provider ref update used by web
 * authoring. The REST PATCH is not atomic on its own, so the adapter must read
 * the current head and refuse a stale base before any write. The test names the
 * Git scenarios that make a non-forced patch insufficient: a force-back to an
 * ancestor is still a fast-forward of the prepared candidate.
 */
class GitHubProviderAdapterRefCasTest {

    private static final String ORGANIZATION = "Acme";
    private static final String REPOSITORY = "Acme/challenge-template";
    private static final long INSTALLATION_ID = 4242L;
    private static final String STALE = "a".repeat(40);
    private static final String CURRENT = "b".repeat(40);
    private static final String NEXT = "c".repeat(40);
    private static final String HEAD = "/repos/" + REPOSITORY + "/git/ref/heads/main";
    private static final String UPDATE = "/repos/" + REPOSITORY + "/git/refs/heads/main";
    private static final String DELETE = "/repos/" + REPOSITORY + "/git/refs/heads/main";
    private static final String CREATE = "/repos/" + REPOSITORY + "/git/refs";
    private static final String GIT_UPDATE = "/" + REPOSITORY + ".git/git-receive-pack";
    private static final String REPORT_OK = "000eunpack ok\n0017ok refs/heads/main\n0000";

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
        properties.getGithub().setGitBaseUrl(wireMock.baseUrl());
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
    void anAncestorForceBackIsRejectedBeforeThePatch() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", STALE, NEXT))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, patchRequestedFor(urlEqualTo(UPDATE)));
    }

    @Test
    void aMissingCurrentBranchIsRejectedWhenAnUpdateWasExpected() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(notFound()));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", CURRENT, NEXT))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, patchRequestedFor(urlEqualTo(UPDATE)));
    }

    @Test
    void aDeleteWithAStaleOldShaNeverReachesTheProvider() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", STALE, null))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, deleteRequestedFor(urlEqualTo(DELETE)));
    }

    @Test
    void aCreationCollisionIsRejectedBeforeTheCreate() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", null, NEXT))
                .isInstanceOf(RepositoryConflictException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo(CREATE)));
    }

    @Test
    void theExactExpectedHeadIsUpdated() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(okJson(REPORT_OK)));

        adapter.updateRefCas(config(), REPOSITORY, "main", CURRENT, NEXT);

        wireMock.verify(1, postRequestedFor(urlEqualTo(GIT_UPDATE)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://github.com/Acme/challenge-template.git",
        "https://github.enterprise.example/Acme/challenge-template"})
    void repositoryUrlsUseTheCanonicalSlugAtTheConfiguredGitOrigin(String repositoryUrl) {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(okJson(REPORT_OK)));

        adapter.updateRefCas(config(), repositoryUrl, "main", CURRENT, NEXT);

        wireMock.verify(1, postRequestedFor(urlEqualTo(GIT_UPDATE)));
    }

    @Test
    void aMissingBranchCanBeCreatedWhenTheCallerExpectedItAbsent() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(notFound()));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(okJson(REPORT_OK)));

        adapter.updateRefCas(config(), REPOSITORY, "main", null, NEXT);

        wireMock.verify(1, postRequestedFor(urlEqualTo(GIT_UPDATE)));
    }

    @Test
    void anOkForAnotherRefStaysUnknown() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(okJson(
                "000eunpack ok\n000fok refs/heads/dev\n0000")));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", CURRENT, NEXT))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void aRejectionWithTrailingBytesStaysUnknown() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(okJson(
                "000eunpack ok\n0035ng refs/heads/main failed to update ref\n0000trailing")));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", CURRENT, NEXT))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void anHttpRedirectStaysUnknown() {
        wireMock.stubFor(get(urlEqualTo(HEAD)).willReturn(head(CURRENT)));
        wireMock.stubFor(post(urlEqualTo(GIT_UPDATE)).willReturn(
                com.github.tomakehurst.wiremock.client.WireMock.aResponse().withStatus(302)));

        assertThatThrownBy(() -> adapter.updateRefCas(config(), REPOSITORY, "main", CURRENT, NEXT))
                .isInstanceOf(ProviderTransientException.class);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder head(String sha) {
        return com.github.tomakehurst.wiremock.client.WireMock.okJson(
                "{\"ref\":\"refs/heads/main\",\"object\":{\"sha\":\"" + sha + "\"}}");
    }

    private static GitCourseConfig config() {
        return new GitCourseConfig(GitProviderType.GITHUB, ORGANIZATION, wireMock.baseUrl());
    }
}
