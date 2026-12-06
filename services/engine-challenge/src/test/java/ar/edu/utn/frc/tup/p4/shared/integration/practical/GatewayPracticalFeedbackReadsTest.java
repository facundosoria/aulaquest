package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionSummaryResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Verifies the Tema 05 feedback reads by correction id and the latest summary (#316). */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalFeedbackReadsTest {
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final String CORRECTION = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
    private static final String BASE = "http://gateway.test/attempts/" + ATTEMPT;

    @Mock
    private GatewayServiceTokenProvider tokens;
    private GatewayPracticalCorrectionClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalCorrectionClient(builder.build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical", "practical-challenge.ping.read"),
                "/attempts/{id}/correction", "/attempts/{attemptId}/corrections/{correctionId}",
                "/attempts/{attemptId}/correction/summary", new ObjectMapper());
        lenient().when(tokens.tokenFor("practical", "practical-challenge.ping.read"))
                .thenReturn("service-token");
    }

    private static String detail(String correctionId, UUID attemptId) {
        return "{\"correction_id\":\"" + correctionId + "\",\"attempt_id\":\"" + attemptId + "\","
                + "\"status\":\"COMPLETED\",\"verdict\":\"PASSED\",\"quality\":90,\"reason\":null,"
                + "\"feedback\":[\"ok\"],\"feedback_items\":[{\"source\":\"CASE\",\"severity\":\"INFO\","
                + "\"message\":\"Pasaste\",\"code\":\"ALL_CASES_PASSED\",\"params\":{\"cases\":1},\"line\":4}],"
                + "\"dimensions\":[{\"dimension\":\"CORRECTNESS\",\"score\":100}],"
                + "\"rubric\":{\"mode\":\"preset\"},\"submitted_sha\":\"abc\","
                + "\"challenge_version_sha\":\"author-only\",\"evaluated_at\":\"2026-09-25T10:00:00Z\"}";
    }

    // --- By correction id ----------------------------------------------------------------------

    @Test
    void readsTheCorrectionByItsIdWithTheServiceTokenAndLanguage() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "en-US"))
                .andRespond(withSuccess(detail(CORRECTION, ATTEMPT), MediaType.APPLICATION_JSON));

        PracticalCorrectionDetailResponse detail = client.findById(ATTEMPT, CORRECTION, "en-US").orElseThrow();

        assertThat(detail.correctionId()).isEqualTo(CORRECTION);
        assertThat(detail.quality()).isEqualByComparingTo("90");
        assertThat(detail.feedbackItems()).singleElement().satisfies(item -> {
            assertThat(item.code()).isEqualTo("ALL_CASES_PASSED");
            assertThat(item.line()).isEqualTo(4);
            assertThat(item.params()).containsEntry("cases", 1);
        });
        assertThat(detail.rubric().path("mode").asText()).isEqualTo("preset");
        assertThat(detail.dimensions().size()).isEqualTo(1);
        server.verify();
    }

    @Test
    void readsTheDimensionExplanationsAndTheStaticEvidenceWithoutDroppingUnknownFields() {
        String body = detail(CORRECTION, ATTEMPT).replace(
                "\"dimensions\":[{\"dimension\":\"CORRECTNESS\",\"score\":100}]",
                "\"dimensions\":[{\"dimension\":\"COMPLEXITY\",\"state\":\"COMPLETED\",\"sub_score\":84.02,"
                        + "\"description\":\"Complejidad estructural.\","
                        + "\"evidence\":{\"cyclomatic_complexity\":6,\"max_nesting_depth\":2,\"issue_count\":0}},"
                        + "{\"dimension\":\"STYLE\",\"state\":\"NOT_APPLICABLE\",\"reason\":\"PARSE_FAILURE\","
                        + "\"description\":\"Se revisan nombres.\",\"field_added_later\":true}]");
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        PracticalCorrectionDetailResponse detail = client.findById(ATTEMPT, CORRECTION, "es-AR").orElseThrow();

        var complexity = detail.dimensions().get(0);
        assertThat(complexity.path("description").asText()).isEqualTo("Complejidad estructural.");
        assertThat(complexity.path("evidence").path("cyclomatic_complexity").asInt()).isEqualTo(6);
        assertThat(complexity.path("evidence").path("issue_count").asInt()).isZero();
        var style = detail.dimensions().get(1);
        assertThat(style.path("reason").asText()).isEqualTo("PARSE_FAILURE");
        assertThat(style.path("field_added_later").asBoolean()).isTrue();
        server.verify();
    }

    @Test
    void sendsNoLanguageWhenTheCallerHasNone() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andExpect(headerDoesNotExist(HttpHeaders.ACCEPT_LANGUAGE))
                .andRespond(withSuccess(detail(CORRECTION, ATTEMPT), MediaType.APPLICATION_JSON));

        assertThat(client.findById(ATTEMPT, CORRECTION, null)).isPresent();
        server.verify();
    }

    @Test
    void dropsAnOversizedLanguageInsteadOfForwardingIt() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andExpect(headerDoesNotExist(HttpHeaders.ACCEPT_LANGUAGE))
                .andRespond(withSuccess(detail(CORRECTION, ATTEMPT), MediaType.APPLICATION_JSON));

        assertThat(client.findById(ATTEMPT, CORRECTION, "x".repeat(101))).isPresent();
        server.verify();
    }

    @Test
    void anUnknownCorrectionIsEmpty() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.findById(ATTEMPT, CORRECTION, "es")).isEmpty();
    }

    @Test
    void rejectsAnotherCorrection() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andRespond(withSuccess(detail("22222222-2222-4222-8222-222222222222", ATTEMPT),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findById(ATTEMPT, CORRECTION, "es"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsTheCorrectionOfAnotherAttempt() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andRespond(withSuccess(detail(CORRECTION, UUID.randomUUID()), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findById(ATTEMPT, CORRECTION, "es"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anUnavailableTema05Propagates() {
        server.expect(requestTo(BASE + "/corrections/" + CORRECTION))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.findById(ATTEMPT, CORRECTION, "es"))
                .isInstanceOf(HttpServerErrorException.class);
    }

    // --- Latest summary --------------------------------------------------------------------------

    @Test
    void readsTheLatestSummaryInTheRequestedLanguage() {
        server.expect(requestTo(BASE + "/correction/summary"))
                .andExpect(header(HttpHeaders.ACCEPT_LANGUAGE, "es-AR"))
                .andRespond(withSuccess("{\"correction_id\":\"" + CORRECTION + "\",\"summary_items\":["
                        + "{\"source\":\"STATIC\",\"severity\":\"WARNING\",\"message\":\"Anidado\"}]}",
                        MediaType.APPLICATION_JSON));

        PracticalCorrectionSummaryResponse summary = client.findSummary(ATTEMPT, "es-AR").orElseThrow();

        assertThat(summary.correctionId()).isEqualTo(CORRECTION);
        assertThat(summary.summaryItems()).singleElement()
                .satisfies(item -> assertThat(item.severity()).isEqualTo("WARNING"));
        server.verify();
    }

    @Test
    void aMissingSummaryIsEmpty() {
        server.expect(requestTo(BASE + "/correction/summary")).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.findSummary(ATTEMPT, "es")).isEmpty();
    }

    // --- Configuration -----------------------------------------------------------------------------

    @Test
    void unconfiguredRoutesFailBeforeAnyCall() {
        GatewayPracticalCorrectionClient unconfigured = new GatewayPracticalCorrectionClient(
                RestClient.builder().build(), tokens,
                new PracticalChallengeGatewayProperties(null, null, "practical", "scope"), "", "", "", new ObjectMapper());

        assertThatThrownBy(() -> unconfigured.findById(ATTEMPT, CORRECTION, "es"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("correction-by-id");
        assertThatThrownBy(() -> unconfigured.findSummary(ATTEMPT, "es"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("summary");
    }
}
