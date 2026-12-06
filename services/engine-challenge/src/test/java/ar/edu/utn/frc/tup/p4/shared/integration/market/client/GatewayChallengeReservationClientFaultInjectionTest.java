package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Fault injection and error contract tests for
 * {@link GatewayChallengeReservationClient}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class GatewayChallengeReservationClientFaultInjectionTest {

    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final String SERVICE_ID = "accounting-service";
    private static final String SCOPE = "accounting:reserve";
    private static final String BASE_URL = "http://gateway.test";
    private static final String PATH = "/api/accounting/courses/{courseId}/challenge-reservations";

    @Mock
    private GatewayServiceTokenProvider tokens;

    private GatewayChallengeReservationClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient restClient = builder.build();

        when(tokens.tokenFor(SERVICE_ID, SCOPE)).thenReturn("test-jwt-token");

        client = new GatewayChallengeReservationClient(
                restClient, tokens, PATH, SERVICE_ID, SCOPE);
    }

    private ReservationInput createInput(ItemReservationPolicy policy) {
        return new ReservationInput(
                ATTEMPT_ID, STUDENT_ID, COURSE_ID,
                ChallengeCategory.NORMAL, ChallengeType.THEORETICAL,
                true, policy, false, null);
    }

    @Test
    @DisplayName("reserve throws AccountingReservationException when token provider fails")
    void reserveThrowsWhenTokenUnavailable() {
        when(tokens.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("Auth server down"));

        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_UNAVAILABLE");
    }

    @Test
    @DisplayName("reserve maps 409 Conflict with rejection reason to business exception")
    void reserveMaps409ConflictToBusinessException() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        String rejectionJson = "{\"reason\":\"NO_LIVES\",\"message\":\"Out of lives\"}";
        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(rejectionJson));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationRejectedException.class)
                .hasMessageContaining("NO_LIVES");
    }

    @Test
    @DisplayName("reserve maps 409 with RESERVATION_IN_PROGRESS to unavailable retryable exception")
    void reserveMaps409InProgressToUnavailable() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        String rejectionJson = "{\"reason\":\"RESERVATION_IN_PROGRESS\",\"message\":\"Pending\"}";
        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(rejectionJson));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_UNAVAILABLE");
    }

    @Test
    @DisplayName("reserve maps 503 with RESERVATION_IN_PROGRESS to unavailable retryable exception")
    void reserveMaps503InProgressToUnavailable() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        // Accounting answers a lock timeout, a deadlock or a duplicate hold this way since tpi-accounting#556.
        String rejectionJson = "{\"reason\":\"RESERVATION_IN_PROGRESS\","
                + "\"code\":\"ACCOUNTING_RESERVATION_IN_PROGRESS\",\"message\":\"Pending\"}";
        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .header(HttpHeaders.RETRY_AFTER, "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(rejectionJson));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOfSatisfying(AccountingReservationException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("ACCOUNTING_RESERVATION_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("reserve maps 400 Bad Request to invalid reservation exception with 502")
    void reserveMaps400ToInvalidReservation() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"reason\":\"MALFORMED\",\"message\":\"Bad data\"}"));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_INVALID");
    }

    @Test
    @DisplayName("reserve maps 503 Service Unavailable to unavailable reservation exception")
    void reserveMaps503ToUnavailable() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_UNAVAILABLE");
    }

    @Test
    @DisplayName("reserve filters duplicate items by effect and validates policy")
    void reserveFiltersDuplicateEffectsTolerantly() {
        ItemReservationPolicy policy = new ItemReservationPolicy(true, List.of("DOUBLE_XP"), 2);
        ReservationInput input = createInput(policy);

        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        String successJson = "{\"student_id\":\"" + STUDENT_ID + "\","
                + "\"course_id\":\"" + COURSE_ID + "\","
                + "\"challenge_id\":\"" + ATTEMPT_ID + "\","
                + "\"life_hold_id\":\"hold-abc-123\","
                + "\"reserved_items\":["
                + "{\"item_instance_id\":\"" + item1 + "\",\"effect\":\"DOUBLE_XP\"},"
                + "{\"item_instance_id\":\"" + item2 + "\",\"effect\":\"DOUBLE_XP\"}"
                + "]}";

        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withSuccess(successJson, MediaType.APPLICATION_JSON));

        ReservationOutcome outcome = client.reserve(input);

        assertThat(outcome).isNotNull();
        assertThat(outcome.lifeHoldId()).isEqualTo("hold-abc-123");
        // Only 1 item retained because the second carries a duplicate effect
        assertThat(outcome.reservedItems()).hasSize(1);
        assertThat(outcome.reservedItems().get(0).itemInstanceId()).isEqualTo(item1);
    }

    @Test
    @DisplayName("reserve throws when response violates items-allowed policy")
    void reserveThrowsWhenItemsNotAllowedButReturned() {
        ReservationInput input = createInput(ItemReservationPolicy.disabled());

        UUID item1 = UUID.randomUUID();
        String json = "{\"life_hold_id\":\"hold-xyz\","
                + "\"reserved_items\":[{\"item_instance_id\":\"" + item1 + "\",\"effect\":\"EXTRA_TIME\"}]}";

        server.expect(requestTo("http://gateway.test/api/accounting/courses/" + COURSE_ID + "/challenge-reservations"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_INVALID");
    }
}
