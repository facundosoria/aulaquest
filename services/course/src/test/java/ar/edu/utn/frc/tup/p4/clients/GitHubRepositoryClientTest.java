package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The client resolves a repository, pins a ref and lists a tree with one call
 * each, and turns every GitHub failure into a stable reason.
 */
class GitHubRepositoryClientTest {

    private static final String API = "https://api.github.test";

    private static final String REPO = API + "/repos/utn/tp-final";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final GitHubToken TOKEN = new GitHubToken("github_pat_" + "a".repeat(40));

    private MockRestServiceServer server;

    private GitHubRepositoryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(API);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GitHubRepositoryClient(builder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    // ---------------------------------------------------------------- repository

    @Test
    void readsARepositoryWithItsNamesAsGitHubSpellsThem() {
        respond(REPO, "{\"name\":\"TP-Final\",\"owner\":{\"login\":\"UTN\"},\"private\":false,"
                + "\"default_branch\":\"main\",\"description\":\"Trabajo final\"}");

        GitHubRepositoryInfo info = client.repository("utn", "tp-final");

        assertThat(info).isEqualTo(new GitHubRepositoryInfo("UTN", "TP-Final", "main", "Trabajo final"));
    }

    @Test
    void aRepositoryWithoutDescriptionHasNone() {
        respond(REPO, "{\"name\":\"tp-final\",\"owner\":{\"login\":\"utn\"},\"default_branch\":\"main\","
                + "\"description\":null}");

        assertThat(client.repository("utn", "tp-final").description()).isNull();
    }

    @Test
    void aPrivateRepositoryIsReportedAsNotFound() {
        respond(REPO, "{\"name\":\"tp-final\",\"owner\":{\"login\":\"utn\"},\"private\":true,"
                + "\"default_branch\":\"main\"}");

        assertReason(() -> client.repository("utn", "tp-final"), Reason.NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 451})
    void aMissingOrBlockedRepositoryIsNotFound(int status) {
        fail(REPO, HttpStatus.valueOf(status), new HttpHeaders());

        assertReason(() -> client.repository("utn", "tp-final"), Reason.NOT_FOUND);
    }

    @Test
    void aBodyWithoutTheExpectedFieldsMeansGitHubIsUnavailable() {
        respond(REPO, "{\"name\":\"tp-final\"}");

        assertReason(() -> client.repository("utn", "tp-final"), Reason.UNAVAILABLE);
    }

    @Test
    void aBodyThatIsNotJsonMeansGitHubIsUnavailable() {
        server.expect(once(), requestTo(REPO)).andRespond(withSuccess("<html>", MediaType.TEXT_HTML));

        assertReason(() -> client.repository("utn", "tp-final"), Reason.UNAVAILABLE);
    }

    // ---------------------------------------------------------------- commits

    @Test
    void pinsABranchWithASlashToItsCommit() {
        // The slash travels encoded inside the query value, as GitHub expects it.
        respond(REPO + "/commits?sha=feature%2Flogin&per_page=1", "[{\"sha\":\"" + SHA + "\"}]");

        assertThat(client.commitSha("utn", "tp-final", "feature/login", null)).isEqualTo(SHA);
    }

    @Test
    void aRefWithoutCommitsIsNotFound() {
        respond(REPO + "/commits?sha=main&per_page=1", "[]");

        assertReason(() -> client.commitSha("utn", "tp-final", "main", null), Reason.REF_NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 409, 422})
    void aRefGitHubCannotResolveIsNotFound(int status) {
        fail(REPO + "/commits?sha=nope&per_page=1", HttpStatus.valueOf(status), new HttpHeaders());

        assertReason(() -> client.commitSha("utn", "tp-final", "nope", null), Reason.REF_NOT_FOUND);
    }

    @Test
    void aCommitIdThatIsNotACommitIdIsRejected() {
        respond(REPO + "/commits?sha=main&per_page=1", "[{\"sha\":\"abc\"}]");

        assertReason(() -> client.commitSha("utn", "tp-final", "main", null), Reason.UNAVAILABLE);
    }

    // ---------------------------------------------------------------- tree

    @Test
    void listsFilesAndFoldersAndLeavesSubmodulesOut() {
        respond(REPO + "/git/trees/" + SHA + "?recursive=1", "{\"truncated\":false,\"tree\":["
                + "{\"path\":\"README.md\",\"type\":\"blob\",\"size\":120},"
                + "{\"path\":\"src\",\"type\":\"tree\"},"
                + "{\"path\":\"src/Main.java\",\"type\":\"blob\",\"size\":5},"
                + "{\"path\":\"libs/shared\",\"type\":\"commit\"}]}");

        GitHubTree tree = client.tree("utn", "tp-final", SHA, null);

        assertThat(tree.truncated()).isFalse();
        assertThat(tree.entries()).containsExactly(
                new GitHubTree.Entry("README.md", false, 120L),
                new GitHubTree.Entry("src", true, null),
                new GitHubTree.Entry("src/Main.java", false, 5L));
    }

    @Test
    void reportsATreeGitHubTruncated() {
        respond(REPO + "/git/trees/" + SHA + "?recursive=1", "{\"truncated\":true,\"tree\":[]}");

        assertThat(client.tree("utn", "tp-final", SHA, null).truncated()).isTrue();
    }

    @Test
    void aTreeWithoutEntriesIsAnUnexpectedBody() {
        respond(REPO + "/git/trees/" + SHA + "?recursive=1", "{\"truncated\":false}");

        assertReason(() -> client.tree("utn", "tp-final", SHA, null), Reason.UNAVAILABLE);
    }

    // ---------------------------------------------------------------- failures

    @Test
    void aSpentQuotaWaitsUntilTheReset() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("x-ratelimit-remaining", "0");
        headers.set("x-ratelimit-reset", String.valueOf(Instant.now().getEpochSecond() + 120));
        fail(REPO, HttpStatus.FORBIDDEN, headers);

        assertThatThrownBy(() -> client.repository("utn", "tp-final"))
                .isInstanceOfSatisfying(GitHubRepositoryException.class, e -> {
                    assertThat(e.getReason()).isEqualTo(Reason.RATE_LIMITED);
                    assertThat(e.getRetryAfterSeconds()).isBetween(100L, 120L);
                });
    }

    @Test
    void aSecondaryLimitUsesRetryAfter() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "60");
        fail(REPO, HttpStatus.TOO_MANY_REQUESTS, headers);

        assertThatThrownBy(() -> client.repository("utn", "tp-final"))
                .isInstanceOfSatisfying(GitHubRepositoryException.class,
                        e -> assertThat(e.getRetryAfterSeconds()).isEqualTo(60L));
    }

    @Test
    void aForbiddenAnswerWithQuotaLeftIsNotARateLimit() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("x-ratelimit-remaining", "12");
        fail(REPO, HttpStatus.FORBIDDEN, headers);

        assertReason(() -> client.repository("utn", "tp-final"), Reason.UNAVAILABLE);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 500, 502, 503})
    void anyOtherFailureMeansGitHubIsUnavailable(int status) {
        fail(REPO, HttpStatus.valueOf(status), new HttpHeaders());

        assertReason(() -> client.repository("utn", "tp-final"), Reason.UNAVAILABLE);
    }

    // ---------------------------------------------------------------- teacher's token

    @Test
    void aPrivateRepositoryIsReadWithTheTeachersToken() {
        server.expect(once(), requestTo(REPO))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN.value()))
                .andRespond(withSuccess("{\"name\":\"tp-final\",\"owner\":{\"login\":\"utn\"},"
                        + "\"private\":true,\"default_branch\":\"main\"}", MediaType.APPLICATION_JSON));

        GitHubRepositoryInfo info = client.repository("utn", "tp-final", TOKEN);

        assertThat(info.privateRepository()).isTrue();
    }

    @Test
    void theTeachersTokenReachesEveryCall() {
        server.expect(once(), requestTo(REPO + "/commits?sha=main&per_page=1"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN.value()))
                .andRespond(withSuccess("[{\"sha\":\"" + SHA + "\"}]", MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(REPO + "/git/trees/" + SHA + "?recursive=1"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN.value()))
                .andRespond(withSuccess("{\"tree\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.commitSha("utn", "tp-final", "main", TOKEN)).isEqualTo(SHA);
        assertThat(client.tree("utn", "tp-final", SHA, TOKEN).entries()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void aTokenGitHubRejectsIsReportedAsSuch(int status) {
        fail(REPO, HttpStatus.valueOf(status), new HttpHeaders());

        assertReason(() -> client.repository("utn", "tp-final", TOKEN), Reason.TOKEN_REJECTED);
    }

    @Test
    void aRepositoryTheTokenCannotSeeIsNotFound() {
        fail(REPO, HttpStatus.NOT_FOUND, new HttpHeaders());

        assertReason(() -> client.repository("utn", "tp-final", TOKEN), Reason.NOT_FOUND);
    }

    @Test
    void anUnreachableGitHubIsUnavailable() {
        server.expect(once(), requestTo(REPO)).andRespond(withException(new SocketTimeoutException("slow")));

        assertReason(() -> client.repository("utn", "tp-final"), Reason.UNAVAILABLE);
    }

    private void respond(String url, String body) {
        server.expect(once(), requestTo(url))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void fail(String url, HttpStatus status, HttpHeaders headers) {
        server.expect(once(), requestTo(url)).andRespond(withStatus(status).headers(headers));
    }

    private static void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, Reason reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(GitHubRepositoryException.class,
                e -> assertThat(e.getReason()).isEqualTo(reason));
    }
}
