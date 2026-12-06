package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxClientProperties;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SandboxDraftGradingValidatorTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String ENDPOINT = "http://gateway.test/api/sandbox/grading/config/validate?organization_id="
            + ORGANIZATION;
    private static final String GRADING = "schemaVersion: 1\nprofile: java\nsuites: []\n";
    private MockRestServiceServer server;
    private ServiceTokenClient tokens;
    private SandboxDraftGradingValidator validator;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        tokens = mock(ServiceTokenClient.class);
        when(tokens.token("sandbox-service", "sandbox.executions.use", ORGANIZATION)).thenReturn("token");
        validator = new SandboxDraftGradingValidator(builder.build(), tokens, new SandboxClientProperties(),
                "/api/sandbox/grading/config/validate");
    }

    @Test
    void validatesTheExactSubmittedTextWithTheCanonicalService() {
        server.expect(requestTo(ENDPOINT)).andExpect(header("Authorization", "Bearer token"))
                .andExpect(content().json("{\"grading_config\":\"schemaVersion: 1\\nprofile: java\\nsuites: []\\n\"}"))
                .andRespond(withSuccess("{\"valid\":true,\"warnings\":[]}", MediaType.APPLICATION_JSON));

        validator.validate(GRADING, ORGANIZATION);

        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"valid\":false}", "not-json"})
    void refusesAnUnusableSuccessBody(String body) {
        server.expect(requestTo(ENDPOINT)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        BugFixBaselineException failure = catchThrowableOfType(BugFixBaselineException.class,
                () -> validator.validate(GRADING, ORGANIZATION));

        assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE);
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 422})
    void returnsAnActionableGradingErrorForRejectedSchemaOrPointTotals(int status) {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.valueOf(status))
                .body("{\"detail\":\"Suites must total 100 points\"}").contentType(MediaType.APPLICATION_JSON));

        BugFixBaselineException failure = catchThrowableOfType(BugFixBaselineException.class,
                () -> validator.validate(GRADING, ORGANIZATION));

        assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID);
        assertThat(failure).hasMessageContaining("100-point");
        assertThat(failure.getCause()).isNotNull();
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 404, 500, 503})
    void neverTreatsAnUnavailableValidatorAsValid(int status) {
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.valueOf(status)));

        BugFixBaselineException failure = catchThrowableOfType(BugFixBaselineException.class,
                () -> validator.validate(GRADING, ORGANIZATION));

        assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(failure.getCode()).isEqualTo(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_GRADING_UNAVAILABLE);
        if (status == 401 || status == 403) {
            verify(tokens).invalidate("sandbox-service", "sandbox.executions.use", ORGANIZATION);
        }
        server.verify();
    }
}
