package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient.ArchiveVersion;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import ar.edu.utn.frc.tup.p4.configs.GitHubArchiveProperties;
import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * The archive is asked for with the teacher's token, read from the host GitHub
 * redirects to without it, and cut off past the size limit.
 */
class GitHubArchiveClientTest {

    private static final String API = "https://api.github.test";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String ZIPBALL = API + "/repos/utn/tp-privado/zipball/" + SHA;

    private static final String ARCHIVE = "https://codeload.github.com/utn/tp-privado/legacy.zip/" + SHA
            + "?token=temporal";

    private static final GitHubToken TOKEN = new GitHubToken("github_pat_" + "a".repeat(40));

    private static final ArchiveVersion VERSION = new ArchiveVersion("utn", "tp-privado", SHA);

    private MockRestServiceServer server;

    private GitHubArchiveClient client;

    @BeforeEach
    void setUp() {
        client = withLimit(1024);
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    void followsTheRedirectWithoutTheToken() {
        redirect(ARCHIVE);
        server.expect(once(), requestTo(ARCHIVE))
                .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess("zip", MediaType.APPLICATION_OCTET_STREAM));
        AtomicReference<String> read = new AtomicReference<>();

        client.read(VERSION, TOKEN, zip -> read.set(new String(zip.readAllBytes())));

        assertThat(read.get()).isEqualTo("zip");
    }

    @Test
    void neverFollowsARedirectToAnotherHost() {
        redirect("https://evil.test/steal");

        assertReason(() -> client.read(VERSION, TOKEN, zip -> { }), Reason.UNAVAILABLE);
    }

    @Test
    void neverFollowsARedirectOverPlainHttp() {
        redirect("http://codeload.github.com/utn/tp-privado/legacy.zip/" + SHA);

        assertReason(() -> client.read(VERSION, TOKEN, zip -> { }), Reason.UNAVAILABLE);
    }

    @Test
    void anArchiveOverTheLimitIsTooLarge() {
        client = withLimit(4);
        redirect(ARCHIVE);
        server.expect(once(), requestTo(ARCHIVE))
                .andRespond(withSuccess("more than four", MediaType.APPLICATION_OCTET_STREAM));

        assertReason(() -> client.read(VERSION, TOKEN, zip -> zip.readAllBytes()), Reason.TOO_LARGE);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void aTokenGitHubRejectsIsReportedAsSuch(int status) {
        server.expect(once(), requestTo(ZIPBALL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertReason(() -> client.read(VERSION, TOKEN, zip -> { }), Reason.TOKEN_REJECTED);
    }

    @Test
    void aCommitTheTokenCannotSeeIsNotFound() {
        server.expect(once(), requestTo(ZIPBALL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertReason(() -> client.read(VERSION, TOKEN, zip -> { }), Reason.NOT_FOUND);
    }

    @Test
    void anUnreachableGitHubIsUnavailable() {
        server.expect(once(), requestTo(ZIPBALL)).andRespond(withException(new SocketTimeoutException("slow")));

        assertReason(() -> client.read(VERSION, TOKEN, zip -> { }), Reason.UNAVAILABLE);
    }

    private void redirect(String location) {
        server.expect(once(), requestTo(ZIPBALL))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN.value()))
                .andRespond(withStatus(HttpStatus.FOUND).location(URI.create(location)));
    }

    private GitHubArchiveClient withLimit(long maxBytes) {
        RestClient.Builder builder = RestClient.builder().baseUrl(API);
        server = MockRestServiceServer.bindTo(builder).build();
        return new GitHubArchiveClient(builder.build(),
                new GitHubRepositoryProperties(API, null, null, null, null, null, null),
                new GitHubArchiveProperties(maxBytes, null, null));
    }

    private static void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, Reason reason) {
        assertThatThrownBy(call).isInstanceOfSatisfying(GitHubRepositoryException.class,
                e -> assertThat(e.getReason()).isEqualTo(reason));
    }
}
