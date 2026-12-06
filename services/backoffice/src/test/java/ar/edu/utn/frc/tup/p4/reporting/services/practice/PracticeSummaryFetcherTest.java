package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t05.PracticeClient;
import ar.edu.utn.frc.tup.p4.reporting.configs.t05.T05ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeSummaryFetcher")
class PracticeSummaryFetcherTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final String COURSE = "6d2b7a64-5c3f-4c58-9b49-0f5f6a9f0a11";

    private static final String BASE = "http://gateway/api/practical-challenge";

    private static final String SUMMARY_URL = BASE + "/courses/" + COURSE + "/attempts/summary";

    private static final String SCOPE = "practical-challenge.course-attempt-summaries.read";

    @Mock
    private ServiceTokenProvider tokens;

    private MockRestServiceServer server;

    private T05ClientProperties properties;

    private PracticeSummaryFetcher fetcher;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        server = MockRestServiceServer.bindTo(builder).build();
        properties = new T05ClientProperties();
        fetcher = new PracticeSummaryFetcher(new PracticeClient(builder.build(), tokens), properties);
    }

    private void tokenIsIssued() {
        when(tokens.tokenForOrganization("practical-challenge-service", SCOPE,
                ORGANIZATION)).thenReturn("token-1");
    }

    @Test
    @DisplayName("the default scope of the token is the plural service scope, not the person permission")
    void summaryScope_default_isThePluralServiceScope() {
        // GIVEN
        T05ClientProperties defaults = new T05ClientProperties();

        // WHEN
        String scope = defaults.getSummaryScope();

        // THEN
        assertEquals(SCOPE, scope);
    }

    @Test
    @DisplayName("fetch - coherent counters: found, read with the token of the organization of the course")
    void fetch_coherentAnswer_isFoundWithTheOrganizationToken() {
        // GIVEN: unknown fields (in_progress, tutor) are ignored
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer token-1"))
                .andRespond(withSuccess("{\"course_id\":\"" + COURSE + "\",\"status\":\"AVAILABLE\","
                        + "\"attempts\":{\"total\":10,\"submitted\":8,\"in_progress\":2,\"late\":3},"
                        + "\"tutor\":{\"students_using\":4}}", MediaType.APPLICATION_JSON));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.FOUND, fetch.kind());
        assertEquals(10, fetch.attempts().getTotal());
        assertEquals(8, fetch.attempts().getSubmitted());
        assertEquals(3, fetch.attempts().getLate());
        server.verify();
    }

    @Test
    @DisplayName("fetch - NO_DATA: the course has no attempts")
    void fetch_noData_isNoData() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"NO_DATA\"}", MediaType.APPLICATION_JSON));

        // WHEN / THEN
        assertEquals(PracticeSummaryFetch.Kind.NO_DATA, fetcher.fetch(COURSE, ORGANIZATION).kind());
    }

    @Test
    @DisplayName("fetch - an AVAILABLE answer without counters is skipped, never read as no attempts")
    void fetch_availableAnswerWithoutCounters_isSkipped() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetch.kind());
        assertNull(fetch.attempts());
    }

    @Test
    @DisplayName("fetch - an empty body is skipped, never read as no attempts")
    void fetch_emptyBody_isSkipped() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL)).andRespond(withSuccess());

        // WHEN / THEN
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
    }

    @Test
    @DisplayName("fetch - a missing or unknown status is skipped even when counters come with it")
    void fetch_missingOrUnknownStatus_isSkipped() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"attempts\":{\"total\":10,\"submitted\":8,\"late\":3}}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"PENDING\",\"attempts\":{\"total\":10,\"submitted\":8,"
                        + "\"late\":3}}", MediaType.APPLICATION_JSON));

        // WHEN / THEN
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
    }

    @Test
    @DisplayName("fetch - incoherent counters (more late than submitted, or a missing one): skipped, never stored")
    void fetch_incoherentCounters_isSkipped() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"AVAILABLE\",\"attempts\":{\"total\":10,\"submitted\":3,"
                        + "\"late\":5}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"AVAILABLE\",\"attempts\":{\"total\":10,\"submitted\":3}}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(SUMMARY_URL))
                .andRespond(withSuccess("{\"status\":\"AVAILABLE\",\"attempts\":{\"total\":2,\"submitted\":3,"
                        + "\"late\":1}}", MediaType.APPLICATION_JSON));

        // WHEN / THEN
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetcher.fetch(COURSE, ORGANIZATION).kind());
    }

    @Test
    @DisplayName("fetch - a missing course (404) only skips that course")
    void fetch_courseNotFound_isSkipped() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.SKIP, fetch.kind());
        assertNull(fetch.attempts());
    }

    @Test
    @DisplayName("fetch - a 403 would repeat for every course: stop, and keep the token")
    void fetch_forbidden_stopsWithoutDroppingTheToken() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.STOP, fetch.kind());
        verify(tokens, never()).invalidateForOrganization("practical-challenge-service",
                SCOPE, ORGANIZATION);
    }

    @Test
    @DisplayName("fetch - a 401 stops the run and drops the rejected token")
    void fetch_unauthorized_stopsAndInvalidatesTheToken() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.STOP, fetch.kind());
        verify(tokens).invalidateForOrganization("practical-challenge-service",
                SCOPE, ORGANIZATION);
    }

    @Test
    @DisplayName("fetch - an outage (5xx) stops the run")
    void fetch_serverError_stops() {
        // GIVEN
        tokenIsIssued();
        server.expect(requestTo(SUMMARY_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        // WHEN / THEN
        assertEquals(PracticeSummaryFetch.Kind.STOP, fetcher.fetch(COURSE, ORGANIZATION).kind());
    }

    @Test
    @DisplayName("fetch - no service token: stop, nothing is called")
    void fetch_noServiceToken_stopsWithoutCalling() {
        // GIVEN
        when(tokens.tokenForOrganization("practical-challenge-service", SCOPE,
                ORGANIZATION)).thenThrow(new ServiceTokenException(HttpStatus.BAD_GATEWAY, "no token", null));

        // WHEN
        PracticeSummaryFetch fetch = fetcher.fetch(COURSE, ORGANIZATION);

        // THEN
        assertEquals(PracticeSummaryFetch.Kind.STOP, fetch.kind());
        server.verify();
    }
}
