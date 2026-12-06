package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** One file of a commit, at an address no file name can change. */
class GitHubRawClientTest {

    private static final String RAW = "https://raw.github.test";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private MockRestServiceServer server;

    private GitHubRawClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(RAW);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GitHubRawClient(builder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    void readsTheBytesOfAFileOfTheCommit() {
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/src/Main.java"))
                .andRespond(withSuccess("class Main {}", MediaType.TEXT_PLAIN));

        assertThat(new String(client.file("utn", "tp", SHA, "src/Main.java"), StandardCharsets.UTF_8))
                .isEqualTo("class Main {}");
    }

    @Test
    void eachSegmentIsEncodedSoANameCannotChangeTheAddress() {
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/docs/gu%C3%ADa%20%231%3F.md"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));

        assertThat(client.file("utn", "tp", SHA, "docs/guía #1?.md")).hasSize(2);
    }

    @Test
    void anEmptyFileHasNoBytes() {
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/.gitkeep")).andRespond(withSuccess());

        assertThat(client.file("utn", "tp", SHA, ".gitkeep")).isEmpty();
    }

    @Test
    void aMissingFileIsNotFound() {
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/README.md"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertReason(Reason.NOT_FOUND);
    }

    @Test
    void aLimitedHostSaysWhenToRetry() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "15");
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/README.md"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers));

        assertReason(Reason.RATE_LIMITED);
    }

    @Test
    void anUnreachableHostIsUnavailable() {
        server.expect(once(), requestTo(RAW + "/utn/tp/" + SHA + "/README.md"))
                .andRespond(withException(new SocketTimeoutException("slow")));

        assertReason(Reason.UNAVAILABLE);
    }

    private void assertReason(Reason reason) {
        assertThatThrownBy(() -> client.file("utn", "tp", SHA, "README.md"))
                .isInstanceOfSatisfying(GitHubRepositoryException.class, e -> assertThat(e.getReason()).isEqualTo(reason));
    }
}
