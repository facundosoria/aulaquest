package ar.edu.utn.frc.tup.p4.jobs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class JwksRefreshJobTest {

    private static final String JWKS_URL = "http://gateway/api/users/.well-known/jwks.json";
    private MockRestServiceServer server;

    private JwksRefreshJob createJob(String url) {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        return new JwksRefreshJob(builder, url);
    }

    @Test
    void initialStatusIsNever() {
        JwksRefreshJob job = createJob(JWKS_URL);
        JwksRefreshJob.Status status = job.currentStatus();

        assertThat(status.result()).isEqualTo("never");
        assertThat(status.keyCount()).isEqualTo(0);
        assertThat(status.kids()).isEmpty();
        assertThat(status.updatedAt()).isNull();
    }

    @Test
    void refreshDoesNothingWhenUrlIsBlankOrNull() {
        JwksRefreshJob jobBlank = createJob("   ");
        jobBlank.refresh();
        assertThat(jobBlank.currentStatus().result()).isEqualTo("never");

        JwksRefreshJob jobNull = createJob(null);
        jobNull.refresh();
        assertThat(jobNull.currentStatus().result()).isEqualTo("never");
    }

    @Test
    void refreshUpdatesStatusOnSuccess() {
        JwksRefreshJob job = createJob(JWKS_URL);

        server.expect(once(), requestTo(JWKS_URL))
                .andRespond(withSuccess(
                        "{\"keys\":[{\"kid\":\"k2\",\"kty\":\"RSA\"},{\"kid\":\"k1\",\"kty\":\"RSA\"}]}",
                        MediaType.APPLICATION_JSON));

        job.refresh();
        server.verify();

        JwksRefreshJob.Status status = job.currentStatus();
        assertThat(status.result()).isEqualTo("ok");
        assertThat(status.keyCount()).isEqualTo(2);
        assertThat(status.kids()).containsExactly("k1", "k2");
        assertThat(status.updatedAt()).isNotNull();
    }

    @Test
    void refreshHandlesMalformedOrMissingKeysList() {
        JwksRefreshJob job = createJob(JWKS_URL);

        server.expect(once(), requestTo(JWKS_URL))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        job.refresh();
        server.verify();

        JwksRefreshJob.Status status = job.currentStatus();
        assertThat(status.result()).isEqualTo("ok");
        assertThat(status.keyCount()).isEqualTo(0);
        assertThat(status.kids()).isEmpty();
    }

    @Test
    void refreshRecordsFailureWithoutThrowing() {
        JwksRefreshJob job = createJob(JWKS_URL);

        server.expect(once(), requestTo(JWKS_URL))
                .andRespond(withServerError());

        job.refresh();
        server.verify();

        JwksRefreshJob.Status status = job.currentStatus();
        assertThat(status.result()).startsWith("failed: ");
        assertThat(status.keyCount()).isEqualTo(0);
    }
}
