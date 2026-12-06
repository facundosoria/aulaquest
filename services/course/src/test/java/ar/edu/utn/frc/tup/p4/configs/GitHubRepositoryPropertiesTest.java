package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Binding of the GitHub repository settings and the headers every call carries. */
class GitHubRepositoryPropertiesTest {

    private static final String API = "https://api.github.test";

    private static final String REPOSITORY_BODY =
            "{\"name\":\"tp\",\"owner\":{\"login\":\"utn\"},\"default_branch\":\"main\"}";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Binding.class);

    @Test
    void fillsTheDefaultsWhenOnlyTheApiIsConfigured() {
        runner.withPropertyValues("app.git.github-repository.api-base-url=" + API).run(context -> {
            GitHubRepositoryProperties properties = context.getBean(GitHubRepositoryProperties.class);
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(3));
            assertThat(properties.maxTreeEntries()).isEqualTo(5000);
            assertThat(properties.maxFileBytes()).isEqualTo(1024L * 1024);
            assertThat(properties.rawBaseUrl()).isEqualTo("https://raw.githubusercontent.com");
            assertThat(properties.refreshCooldown()).isEqualTo(Duration.ofMinutes(1));
            assertThat(properties.authenticated()).isFalse();
        });
    }

    @Test
    void bindsEveryValue() {
        runner.withPropertyValues("app.git.github-repository.api-base-url=" + API,
                "app.git.github-repository.token=ghp_secret",
                "app.git.github-repository.timeout=PT5S",
                "app.git.github-repository.max-tree-entries=20",
                "app.git.github-repository.raw-base-url=https://raw.test",
                "app.git.github-repository.max-file-bytes=2048",
                "app.git.github-repository.refresh-cooldown=PT0S").run(context -> {
                    GitHubRepositoryProperties properties = context.getBean(GitHubRepositoryProperties.class);
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(5));
                    assertThat(properties.maxTreeEntries()).isEqualTo(20);
                    assertThat(properties.rawBaseUrl()).isEqualTo("https://raw.test");
                    assertThat(properties.maxFileBytes()).isEqualTo(2048L);
                    assertThat(properties.refreshCooldown()).isZero();
                    assertThat(properties.authenticated()).isTrue();
                });
    }

    @Test
    void aBlankApiOrABadLimitFailsTheStartupNamingTheProperty() {
        runner.withPropertyValues("app.git.github-repository.api-base-url= ").run(context ->
                assertThat(context).getFailure().rootCause().hasMessageContaining("api-base-url"));
        runner.withPropertyValues("app.git.github-repository.api-base-url=" + API,
                "app.git.github-repository.max-tree-entries=0").run(context ->
                assertThat(context).getFailure().rootCause().hasMessageContaining("max-tree-entries"));
        assertThatThrownBy(() -> new GitHubRepositoryProperties(API, null, null, Duration.ZERO, null, null, null))
                .hasMessageContaining("timeout");
        assertThatThrownBy(() -> new GitHubRepositoryProperties(API, null, null, null, null, 0L, null))
                .hasMessageContaining("max-file-bytes");
        assertThatThrownBy(() -> new GitHubRepositoryProperties(API, "file:///etc", null, null, null, null, null))
                .hasMessageContaining("raw-base-url");
        assertThatThrownBy(() -> new GitHubRepositoryProperties(API, null, null, null, null, null,
                Duration.ofSeconds(-1))).hasMessageContaining("refresh-cooldown");
    }

    @Test
    void theTokenNeverShowsInTheTextOfTheSettings() {
        GitHubRepositoryProperties properties =
                new GitHubRepositoryProperties(API, null, "ghp_secret", null, null, null, null);

        assertThat(properties.toString()).doesNotContain("ghp_secret").contains("***");
    }

    @Test
    void callsCarryTheTokenTheUserAgentAndTheApiVersion() {
        RestClient.Builder builder = HttpClientConfig.githubDefaults(RestClient.builder(),
                new GitHubRepositoryProperties(API, null, "ghp_secret", null, null, null, null));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), requestTo(API + "/repos/utn/tp"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer ghp_secret"))
                .andExpect(header(HttpHeaders.USER_AGENT, "tpi-course-service"))
                .andExpect(header("X-GitHub-Api-Version", "2022-11-28"))
                .andRespond(withSuccess(REPOSITORY_BODY, MediaType.APPLICATION_JSON));

        new GitHubRepositoryClient(builder.build()).repository("utn", "tp");

        server.verify();
    }

    @Test
    void theTeachersTokenReplacesTheOneOfTheService() {
        GitHubToken teacher = new GitHubToken("github_pat_" + "t".repeat(40));
        RestClient.Builder builder = HttpClientConfig.githubDefaults(RestClient.builder(),
                new GitHubRepositoryProperties(API, null, "ghp_secret", null, null, null, null));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), requestTo(API + "/repos/utn/tp"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + teacher.value()))
                .andRespond(withSuccess(REPOSITORY_BODY, MediaType.APPLICATION_JSON));

        new GitHubRepositoryClient(builder.build()).repository("utn", "tp", teacher);

        server.verify();
    }

    @Test
    void withoutATokenCallsAreAnonymous() {
        RestClient.Builder builder = HttpClientConfig.githubDefaults(RestClient.builder(),
                new GitHubRepositoryProperties(API, null, "", null, null, null, null));
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(once(), requestTo(API + "/repos/utn/tp"))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess(REPOSITORY_BODY, MediaType.APPLICATION_JSON));

        new GitHubRepositoryClient(builder.build()).repository("utn", "tp");

        server.verify();
    }

    @Test
    void theBeansAreBuiltFromTheSettings() {
        GitHubRepositoryProperties properties =
                new GitHubRepositoryProperties(API, null, "ghp_secret", null, null, null, null);

        assertThat(new HttpClientConfig().githubRestClient(properties)).isNotNull();
        assertThat(new HttpClientConfig().githubRawRestClient(properties)).isNotNull();
        assertThat(new HttpClientConfig().githubArchiveRestClient(properties,
                new GitHubArchiveProperties(null, null, null))).isNotNull();
    }

    /** Registers only the settings under test. */
    @org.springframework.boot.context.properties.EnableConfigurationProperties(GitHubRepositoryProperties.class)
    static class Binding {
    }
}
