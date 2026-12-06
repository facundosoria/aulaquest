package ar.edu.utn.frc.tup.p4.job;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class JwksRefreshJobTest {

    private static final String JWKS_URL = "http://users.test/.well-known/jwks.json";

    private MockRestServiceServer server;
    private JwksRefreshJob job;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        job = new JwksRefreshJob(builder, JWKS_URL);
    }

    @Test
    void refreshesStatusWithPublishedKeys() {
        server.expect(requestTo(JWKS_URL))
                .andRespond(withSuccess("{\"keys\":[{\"kid\":\"b\"},{\"kid\":\"a\"}]}",
                        MediaType.APPLICATION_JSON));

        job.refresh();

        JwksRefreshJob.Status status = job.status();
        assertThat(status.result()).isEqualTo("ok");
        assertThat(status.count()).isEqualTo(2);
        assertThat(status.kids()).containsExactly("a", "b");
        assertThat(status.updatedAt()).isNotNull();
    }

    @Test
    void toleratesJwksWithoutKeys() {
        server.expect(requestTo(JWKS_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        job.refresh();

        assertThat(job.status().result()).isEqualTo("ok");
        assertThat(job.status().count()).isZero();
        assertThat(job.status().kids()).isEmpty();
    }

    @Test
    void onFailureKeepsLastSuccessfulData() {
        server.expect(requestTo(JWKS_URL))
                .andRespond(withSuccess("{\"keys\":[{\"kid\":\"a\"}]}", MediaType.APPLICATION_JSON));
        job.refresh();

        server.reset();
        server.expect(requestTo(JWKS_URL)).andRespond(withServerError());
        job.refresh();

        JwksRefreshJob.Status status = job.status();
        assertThat(status.result()).isEqualTo("failure: InternalServerError");
        assertThat(status.count()).isEqualTo(1);
        assertThat(status.kids()).containsExactly("a");
        assertThat(status.updatedAt()).isNotNull();
    }

    @Test
    void initialStatusIsNever() {
        JwksRefreshJob.Status status = job.status();
        assertThat(status.result()).isEqualTo("never");
        assertThat(status.count()).isZero();
        assertThat(status.kids()).isEmpty();
        assertThat(status.updatedAt()).isNull();
    }
}
