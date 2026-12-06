package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * The additive {@code component_stacks} member of the dispatch body: present only when stacks are given, and the
 * body of every other attempt stays byte for byte what it was.
 */
class RestSandboxExecutionClientComponentStacksTest {

    private static final String SUBMIT_URL = "http://gateway.test/api/sandbox/executions?organization_id="
            + SandboxOrganizationResolverTestSupport.ORGANIZATION_ID;

    private static final String ACCEPTED = "{\"execution_id\":\"exec-1\",\"status\":\"QUEUED\"}";

    private static final String LEGACY_BODY = "{\"profile_id\":\"java21-junit\",\"student_id\":\"student-1\","
            + "\"course_id\":\"course-1\",\"attempt_id\":\"attempt-1\","
            + "\"source\":{\"repo\":\"owner/attempt\",\"sha\":\"delivered-sha\"},"
            + "\"tests\":{\"repo\":\"owner/template\",\"sha\":\"pinned-tests-sha\",\"path\":\"tests\"}}";

    private MockRestServiceServer server;

    private RestSandboxExecutionClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestSandboxExecutionClient(builder.build(), new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(), SandboxOrganizationResolverTestSupport.resolved());
    }

    @Test
    void aRequestWithoutStacksKeepsTheLegacyBodyByteForByte() {
        server.expect(requestTo(SUBMIT_URL)).andExpect(content().string(LEGACY_BODY))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED));

        client.submitExecution(base().build());

        server.verify();
    }

    @Test
    void anEmptyListIsOmittedLikeNoList() {
        server.expect(requestTo(SUBMIT_URL)).andExpect(content().string(LEGACY_BODY))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED));

        client.submitExecution(base().componentStacks(List.of()).build());

        server.verify();
    }

    @Test
    void stacksTravelAsSnakeCaseAtTheEndOfTheBody() {
        String stacks = ",\"component_stacks\":[{\"component_id\":\"api\",\"stack_id\":\"spring-boot\"},"
                + "{\"component_id\":\"svc\",\"stack_id\":\"aspnet-core\"}]}";
        server.expect(requestTo(SUBMIT_URL))
                .andExpect(content().string(LEGACY_BODY.substring(0, LEGACY_BODY.length() - 1) + stacks))
                .andExpect(content().string(not(containsString("componentId"))))
                .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(ACCEPTED));

        client.submitExecution(base().componentStacks(List.of(new ComponentStack("api", "spring-boot"),
                new ComponentStack("svc", "aspnet-core"))).build());

        server.verify();
    }

    private static SandboxExecutionRequest.SandboxExecutionRequestBuilder base() {
        return SandboxExecutionRequest.builder().attemptId("attempt-1").profileId("java21-junit")
                .studentId("student-1").courseId("course-1").sourceRepo("owner/attempt").sourceSha("delivered-sha")
                .testsRepo("owner/template").testsSha("pinned-tests-sha").testsPath("tests")
                .idempotencyKey("attempt-1");
    }
}
