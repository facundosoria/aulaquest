package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class JwksRefreshJobTest {

    private static final String URL = "http://gateway.test/.well-known/jwks.json";

    private MockRestServiceServer server;
    private JwksRefreshJob job;

    @BeforeEach
    void setUp() {
        final RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        job = new JwksRefreshJob(builder, URL);
    }

    @Test
    void startsAsNever() {
        assertThat(job.status().result()).isEqualTo("never");
    }

    @Test
    void recordsKeyCountAndSortedKids() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"keys\":[{\"kid\":\"b\"},{\"kid\":\"a\"}]}", MediaType.APPLICATION_JSON));

        job.refresh();

        assertThat(job.status().result()).isEqualTo("ok");
        assertThat(job.status().keyCount()).isEqualTo(2);
        assertThat(job.status().kids()).containsExactly("a", "b");
        assertThat(job.status().updatedAt()).isNotNull();
    }

    @Test
    void treatsADocumentWithoutKeysAsEmpty() {
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        job.refresh();

        assertThat(job.status().result()).isEqualTo("ok");
        assertThat(job.status().keyCount()).isZero();
    }

    @Test
    void keepsTheLastKnownKeysWhenARefreshFails() {
        server.expect(requestTo(URL)).andRespond(withSuccess(
                "{\"keys\":[{\"kid\":\"a\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withServerError());

        job.refresh();
        job.refresh();

        assertThat(job.status().result()).isEqualTo("failed");
        assertThat(job.status().kids()).containsExactly("a");
    }
}
