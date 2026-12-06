package ar.edu.utn.frc.tup.p4.shared.integration.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationInput;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReconciliationRequiredException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GatewayChallengeReservationClientTest {

    private static final String PATH = "/api/accounting/courses/{courseId}/challenge-reservations";
    private static final String RELEASE_FAILED = "ACCOUNTING_RESERVATION_RELEASE_FAILED";
    private static final String RESERVATION_UNAVAILABLE = "ACCOUNTING_RESERVATION_UNAVAILABLE";
    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID challenge = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final UUID item = UUID.randomUUID();
    private MockRestServiceServer server;
    private GatewayChallengeReservationClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        server = MockRestServiceServer.bindTo(builder).build();
        GatewayServiceTokenProvider tokens = Mockito.mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("accounting-service", "accounting.reservation.write")).thenReturn("token");
        client = new GatewayChallengeReservationClient(builder.build(), tokens, PATH,
                "accounting-service", "accounting.reservation.write");
    }

    @Test
    void shieldDoesNotRequireAMultiplier() {
        String shield = "{\"item_instance_id\":\"" + item + "\",\"effect\":\"ABSORB_FAILURE\"}";
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + shield + "]"), MediaType.APPLICATION_JSON));

        var reserved = client.reserve(attempt(ChallengeType.THEORETICAL, false)).reservedItems().getFirst();

        assertThat(reserved.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(reserved.multiplier()).isNull();
        server.verify();
    }

    @Test
    void readsTheAccountingMultiplierWithoutReplacingIt() {
        String boost = "{\"item_instance_id\":\"" + item
                + "\",\"effect\":\"BOOST_COINS\",\"multiplier\":2.75}";
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + boost + "]"), MediaType.APPLICATION_JSON));

        var reserved = client.reserve(attempt(ChallengeType.THEORETICAL, false)).reservedItems().getFirst();

        assertThat(reserved.effect()).isEqualTo("BOOST_COINS");
        assertThat(reserved.multiplier()).isEqualByComparingTo(new BigDecimal("2.75"));
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"BOOST_XP,null", "BOOST_COINS,0", "BOOST_XP,-2", "BOOST_COINS,1",
            "BOOST_XP,1.123", "BOOST_COINS,10000"})
    void discardsABoostWithoutAUsableAccountingFactor(String effect, String multiplier) {
        String boost = "{\"item_instance_id\":\"" + item + "\",\"effect\":\"" + effect
                + "\",\"multiplier\":" + multiplier + "}";
        String shield = "{\"item_instance_id\":\"" + UUID.randomUUID()
                + "\",\"effect\":\"ABSORB_FAILURE\"}";
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + boost + "," + shield + "]"), MediaType.APPLICATION_JSON));

        var reserved = client.reserve(attempt(ChallengeType.THEORETICAL, false)).reservedItems();

        assertThat(reserved).extracting(ReservedItem::effect).containsExactly("ABSORB_FAILURE");
        server.verify();
    }

    @Test
    void postsReservationAndReadsReservedInstanceIds() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer token"))
                .andExpect(jsonPath("$.student_id").value(student.toString()))
                .andExpect(jsonPath("$.challenge_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.challenge_type").value("NORMAL"))
                .andExpect(jsonPath("$.content_type").value("THEORETICAL"))
                .andExpect(jsonPath("$.life_at_stake").value(true))
                .andExpect(jsonPath("$.item_filter.items_allowed").value(true))
                .andExpect(jsonPath("$.item_filter.allowed_effects").isEmpty())
                .andExpect(jsonPath("$.item_filter.max_items").doesNotExist())
                .andExpect(jsonPath("$.pinned_item_instance_ids").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.reservation_generation").doesNotHaveJsonPath())
                .andRespond(withSuccess(response("[" + itemJson() + "]"), MediaType.APPLICATION_JSON));

        assertThat(itemIds(client.reserve(attempt(ChallengeType.THEORETICAL, true)))).containsExactly(item);
        server.verify();
    }

    @Test
    void postsReservationAndReadsReservedItemsWithEffects() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[" + itemJson() + "]"), MediaType.APPLICATION_JSON));

        var items = client.reserve(attempt(ChallengeType.THEORETICAL, false)).reservedItems();
        assertThat(items).hasSize(1);
        assertThat(items.get(0).itemInstanceId()).isEqualTo(item);
        assertThat(items.get(0).effect()).isEqualTo("SCORE");
        server.verify();
    }

    @Test
    void emptyReservationProducesNoItems() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        assertThat(client.reserve(attempt(ChallengeType.PRACTICAL, false)).reservedItems()).isEmpty();
        server.verify();
    }

    @Test
    void acceptsEmptyReservationWhenItemsAreDisabled() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(jsonPath("$.life_at_stake").value(true))
                .andExpect(jsonPath("$.is_exam").doesNotExist())
                .andExpect(jsonPath("$.item_filter.items_allowed").value(false))
                .andExpect(jsonPath("$.item_filter.allowed_effects").isEmpty())
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        ReservationInput input = new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, true, new ItemReservationPolicy(false, List.of(), null));

        assertThat(client.reserve(input).reservedItems()).isEmpty();
        server.verify();
    }

    @Test
    void sendsReportedExamStatusAndOmitsItWhenUnknown() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.is_exam").value(true))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        ReservationInput input = new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, ItemReservationPolicy.unrestricted(), true, null);

        assertThat(client.reserve(input).reservedItems()).isEmpty();
        server.verify();
    }

    @Test
    void sendsAnExplicitFalseExamStatus() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.is_exam").value(false))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        ReservationInput input = new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, ItemReservationPolicy.unrestricted(), false, null);

        assertThat(client.reserve(input).reservedItems()).isEmpty();
        server.verify();
    }

    @Test
    void rejectsReservedItemWhenItemsAreDisabled() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[" + itemJson() + "]"), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(false, List.of(), null));

        assertThatThrownBy(() -> client.reserve(input))
                .isInstanceOf(AccountingReservationException.class)
                .satisfies(failure -> assertThat(((AccountingReservationException) failure).getStatus().value())
                        .isEqualTo(502));
        server.verify();
    }

    @Test
    void acceptsOnlyTheConfiguredEffect() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(jsonPath("$.item_filter.items_allowed").value(true))
                .andExpect(jsonPath("$.item_filter.allowed_effects[0]").value("ABSORB_FAILURE"))
                .andExpect(jsonPath("$.item_filter.max_items").value(1))
                .andRespond(withSuccess(response("[" + itemJson(item, "ABSORB_FAILURE") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 1));

        assertThat(itemIds(client.reserve(input))).containsExactly(item);
        server.verify();
    }

    @Test
    void sendsAnUnknownEffectUnchangedAndAcceptsAnEmptyReservation() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(jsonPath("$.item_filter.allowed_effects[0]").value("PROTECT_LIFE"))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("PROTECT_LIFE"), null));

        assertThat(client.reserve(input).reservedItems()).isEmpty();
        server.verify();
    }

    @Test
    void reservesTheShieldWhenTheChallengeAllowsTheShieldAlias() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.item_filter.allowed_effects[0]").value("ABSORB_FAILURE"))
                .andRespond(withSuccess(response("[" + itemJson(item, "ABSORB_FAILURE") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("SHIELD"), 1));

        assertThat(itemIds(client.reserve(input))).containsExactly(item);
        server.verify();
    }

    @Test
    void translatesTheShieldAliasAndSendsBoostAliasesAsMercadoPublishesThem() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.item_filter.allowed_effects[0]").value("ABSORB_FAILURE"))
                .andExpect(jsonPath("$.item_filter.allowed_effects[1]").value("BOOST_XP"))
                .andExpect(jsonPath("$.item_filter.allowed_effects[2]").value("BOOST_COINS"))
                .andExpect(jsonPath("$.item_filter.allowed_effects[3]").doesNotExist())
                .andRespond(withSuccess(response("[" + itemJson(item, "ABSORB_FAILURE") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true,
                List.of("SHIELD", "ABSORB_FAILURE", "BOOST_XP", "BOOST_COINS"), null));

        assertThat(itemIds(client.reserve(input))).containsExactly(item);
        server.verify();
    }

    @Test
    void reservesABoostWhenTheChallengeAllowsTheBoostAlias() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.item_filter.allowed_effects[0]").value("BOOST_XP"))
                .andRespond(withSuccess(response("[" + itemJson(item, "BOOST_XP") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("BOOST_XP"), 1));

        assertThat(itemIds(client.reserve(input))).containsExactly(item);
        server.verify();
    }

    @Test
    void sendsTheCompleteReservationBodyWithTheAttemptIdentityAndTranslatedEffects() {
        String expectedBody = "{"
                + "\"student_id\":\"" + student + "\","
                + "\"challenge_id\":\"" + attemptId + "\","
                + "\"challenge_type\":\"NORMAL\","
                + "\"content_type\":\"THEORETICAL\","
                + "\"life_at_stake\":false,"
                + "\"item_filter\":{"
                + "\"items_allowed\":true,"
                + "\"allowed_effects\":[\"ABSORB_FAILURE\"],"
                + "\"max_items\":1"
                + "}}";
        server.expect(requestTo(reservationUrl()))
                .andExpect(content().json(expectedBody, true))
                .andRespond(withSuccess(response("[" + itemJson(item, "ABSORB_FAILURE") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("SHIELD"), 1));

        assertThat(itemIds(client.reserve(input))).containsExactly(item);
        server.verify();
    }

    @Test
    void rejectsItemWithAnUnconfiguredEffect() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[" + itemJson(item, "BOOST_XP") + "]"),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 1));

        assertThatThrownBy(() -> client.reserve(input)).isInstanceOf(AccountingReservationException.class);
        server.verify();
    }

    @Test
    void rejectsReservationAboveTheConfiguredMaximum() {
        UUID secondItem = UUID.randomUUID();
        String items = "[" + itemJson(item, "ABSORB_FAILURE") + ","
                + itemJson(secondItem, "BOOST_XP") + "]";
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE", "BOOST_XP"), 1));

        assertThatThrownBy(() -> client.reserve(input)).isInstanceOf(AccountingReservationException.class);
        server.verify();
    }

    @Test
    void toleratesDuplicateItemsOfSameEffectKeepingFirstAndLoggingWarning() {
        UUID secondItem = UUID.randomUUID();
        String items = "[" + itemJson(item, "ABSORB_FAILURE") + ","
                + itemJson(secondItem, "ABSORB_FAILURE") + "]";
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 1));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(item);
        assertThat(outcome.reservedItems()).hasSize(1);
        assertThat(outcome.reservedItems().get(0).itemInstanceId()).isEqualTo(item);
        assertThat(outcome.reservedItems().get(0).effect()).isEqualTo("ABSORB_FAILURE");
        server.verify();
    }

    @Test
    void toleratesDuplicateBoostsKeepingFirstInstance() {
        UUID secondItem = UUID.randomUUID();
        String items = "[" + itemJson(item, "BOOST_XP") + ","
                + itemJson(secondItem, "BOOST_XP") + "]";
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("BOOST_XP"), 2));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(item);
        assertThat(outcome.reservedItems()).hasSize(1);
        server.verify();
    }

    @Test
    void toleratesMultipleDuplicateShieldsKeepingFirstInstance() {
        UUID secondItem = UUID.randomUUID();
        UUID thirdItem = UUID.randomUUID();
        String items = "[" + itemJson(item, "ABSORB_FAILURE") + ","
                + itemJson(secondItem, "ABSORB_FAILURE") + ","
                + itemJson(thirdItem, "ABSORB_FAILURE") + "]";
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("SHIELD"), 3));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(item);
        assertThat(outcome.reservedItems()).hasSize(1);
        assertThat(outcome.reservedItems().get(0).itemInstanceId()).isEqualTo(item);
        assertThat(outcome.reservedItems().get(0).effect()).isEqualTo("ABSORB_FAILURE");
        server.verify();
    }
    @Test
    void zeroMaximumRejectsAnyReservedItem() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(jsonPath("$.item_filter.max_items").value(0))
                .andRespond(withSuccess(response("[" + itemJson() + "]"), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 0));

        assertThatThrownBy(() -> client.reserve(input)).isInstanceOf(AccountingReservationException.class);
        server.verify();
    }

    @Test
    void acceptsResponseThatStillCarriesExpiresAt() {
        String legacy = response("[" + itemJson() + "]")
                .replace(",\"reserved_items\"", ",\"expires_at\":\"2026-09-27T18:00:00Z\",\"reserved_items\"");
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(legacy, MediaType.APPLICATION_JSON));

        assertThat(itemIds(client.reserve(attempt(ChallengeType.THEORETICAL, true)))).containsExactly(item);
        server.verify();
    }

    @Test
    void reservesOnlyItemsWhenNoLifeIsAtStake() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andExpect(jsonPath("$.life_at_stake").value(false))
                .andExpect(jsonPath("$.ttl_seconds").doesNotExist())
                .andRespond(withSuccess(response("[" + itemJson() + "]")
                        .replaceFirst("\"life_hold_id\":\"[^\"]+\"", "\"life_hold_id\":null"),
                        MediaType.APPLICATION_JSON));

        ReservationOutcome outcome = client.reserve(attempt(ChallengeType.PRACTICAL, false));

        assertThat(outcome.lifeHoldId()).isNull();
        assertThat(itemIds(outcome)).containsExactly(item);
        server.verify();
    }

    @Test
    void rejectsMissingLifeHoldWhenLifeIsAtStake() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[]")
                        .replaceFirst("\"life_hold_id\":\"[^\"]+\"", "\"life_hold_id\":null"),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOf(AccountingReservationException.class)
                .satisfies(failure -> assertThat(((AccountingReservationException) failure).getStatus().value())
                        .isEqualTo(502));
    }

    @Test
    void readsAccountingResponseWithTransitionalCamelCaseKeys() {
        String hold = UUID.randomUUID().toString();
        String items = "[" + itemJson() + "]";
        String body = "{\"life_hold_id\":\"" + hold + "\",\"student_id\":\"" + student
                + "\",\"course_id\":\"" + course + "\",\"challenge_id\":\"" + attemptId
                + "\",\"reserved_items\":" + items + ",\"lifeHoldId\":\"" + hold + "\",\"studentId\":\"" + student
                + "\",\"courseId\":\"" + course + "\",\"challengeId\":\"" + attemptId
                + "\",\"reservedItems\":[{\"itemInstanceId\":\"" + item + "\",\"effect\":\"SCORE\"}]}";
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        ReservationOutcome outcome = client.reserve(attempt(ChallengeType.THEORETICAL, true));

        assertThat(outcome.lifeHoldId()).isEqualTo(hold);
        assertThat(itemIds(outcome)).containsExactly(item);
        server.verify();
    }

    @Test
    void rejectsResponseWithChallengeDefinitionIdInsteadOfAttemptId() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("[]").replace(attemptId.toString(), challenge.toString()),
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOf(AccountingReservationException.class);
    }

    @Test
    void rejectsMissingReservedItems() {
        server.expect(requestTo("http://gateway/api/accounting/courses/" + course + "/challenge-reservations"))
                .andRespond(withSuccess(response("null"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.PRACTICAL, true)))
                .isInstanceOf(AccountingReservationException.class);
    }

    @Test
    void tokenUnavailabilityMapsToServiceUnavailable() {
        GatewayServiceTokenProvider failing = Mockito.mock(GatewayServiceTokenProvider.class);
        when(failing.tokenFor("accounting-service", "accounting.reservation.write"))
                .thenThrow(new ServiceTokenUnavailableException("unavailable"));
        GatewayChallengeReservationClient failingClient = new GatewayChallengeReservationClient(
                RestClient.builder().baseUrl("http://gateway").build(), failing, PATH,
                "accounting-service", "accounting.reservation.write");

        assertThatThrownBy(() -> failingClient.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOf(AccountingReservationException.class)
                .satisfies(failure -> assertThat(((AccountingReservationException) failure).getStatus().value())
                        .isEqualTo(503));
    }

    @ParameterizedTest
    @CsvSource({
        "409, INSUFFICIENT_LIVES",
        "409, ACCOUNT_INACTIVE",
        "409, ITEM_NOT_AVAILABLE",
        "409, CHALLENGE_ALREADY_RESOLVED",
        "404, ACCOUNT_NOT_FOUND",
        "409, A_REASON_ACCOUNTING_ADDS_LATER"
    })
    void businessRefusalCarriesTheAccountingReason(int status, String reason) {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withStatus(HttpStatus.valueOf(status))
                        .contentType(MediaType.APPLICATION_JSON).body(rejection(reason)));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOfSatisfying(AccountingReservationRejectedException.class, refusal -> {
                    assertThat(refusal.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(refusal.getCode()).isEqualTo("ACCOUNTING_RESERVATION_REJECTED");
                    assertThat(refusal.getReason()).isEqualTo(reason);
                });
        server.verify();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "409 | {\"reason\":\"RESERVATION_IN_PROGRESS\",\"message\":\"Another reservation is running\"}",
        "409 | {\"message\":\"Refused without a reason\"}",
        "404 | ''",
        "404 | <html>No route</html>",
        "401 | ''",
        "403 | ''",
        "429 | ''",
        "500 | {\"reason\":\"INSUFFICIENT_LIVES\"}",
        "503 | ''"
    })
    void refusalWithoutAnActionableReasonStaysRetryable(int status, String body) {
        MediaType type = body.startsWith("{") ? MediaType.APPLICATION_JSON : MediaType.TEXT_HTML;
        server.expect(requestTo(reservationUrl()))
                .andRespond(withStatus(HttpStatus.valueOf(status)).contentType(type).body(body));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOfSatisfying(AccountingReservationException.class,
                        failure -> assertThat(failure.getStatus().value()).isEqualTo(503));
    }

    @Test
    void invalidRequestRefusalIsNotRetryable() {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON).body(rejection("INVALID_REQUEST")));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOfSatisfying(AccountingReservationException.class,
                        failure -> assertThat(failure.getStatus().value()).isEqualTo(502));
    }

    @Test
    void transportFailureStaysRetryable() {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withException(new IOException("connection reset")));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOfSatisfying(AccountingReservationException.class,
                        failure -> assertThat(failure.getStatus().value()).isEqualTo(503));
    }

    @ParameterizedTest
    @CsvSource({"RECOVERY, LIVES", "LLM, LLM"})
    void mapsRecoveryAndLlmCategoriesToTheirAttemptTypes(ChallengeCategory category, String expected) {
        server.expect(requestTo(reservationUrl()))
                .andExpect(jsonPath("$.challenge_type").value(expected))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        client.reserve(new ReservationInput(
                attemptId, student, course, category, ChallengeType.THEORETICAL, false));

        server.verify();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "{\"reason\":\"INVALID_REQUEST\"} | application/json",
        "<html>Bad body</html> | text/html"
    })
    void anInvalidRequestWithoutAnActionableMessageIsStillNotRetryable(String body, String contentType) {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.valueOf(contentType)).body(body));

        assertThatThrownBy(() -> client.reserve(attempt(ChallengeType.THEORETICAL, true)))
                .isInstanceOfSatisfying(AccountingReservationException.class,
                        failure -> assertThat(failure.getStatus().value()).isEqualTo(502));
        server.verify();
    }

    @Test
    void toleratesInterleavedDuplicatesAcrossMultipleEffects() {
        UUID itemXp1 = UUID.randomUUID();
        UUID itemShield1 = UUID.randomUUID();
        UUID itemXp2 = UUID.randomUUID();
        UUID itemCoins1 = UUID.randomUUID();
        UUID itemShield2 = UUID.randomUUID();
        UUID itemCoins2 = UUID.randomUUID();

        String items = "["
                + itemJson(itemXp1, "BOOST_XP") + ","
                + itemJson(itemShield1, "ABSORB_FAILURE") + ","
                + itemJson(itemXp2, "BOOST_XP") + ","
                + itemJson(itemCoins1, "BOOST_COINS") + ","
                + itemJson(itemShield2, "ABSORB_FAILURE") + ","
                + itemJson(itemCoins2, "BOOST_COINS") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(
                true, List.of("BOOST_XP", "ABSORB_FAILURE", "BOOST_COINS"), 3));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(itemXp1, itemShield1, itemCoins1);
        server.verify();
    }

    @Test
    void toleratesDuplicateAliasAndCanonicalEffectKeepingFirstInstance() {
        UUID itemShield = UUID.randomUUID();
        UUID itemAbsorb = UUID.randomUUID();
        String items = "[" + itemJson(itemShield, "SHIELD") + ","
                + itemJson(itemAbsorb, "ABSORB_FAILURE") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("SHIELD", "ABSORB_FAILURE"), 2));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(itemShield);
        assertThat(outcome.reservedItems()).hasSize(1);
        server.verify();
    }

    @Test
    void toleratesDuplicateInstanceIdWhenSameIdIsRepeated() {
        UUID sharedId = UUID.randomUUID();
        String items = "[" + itemJson(sharedId, "ABSORB_FAILURE") + ","
                + itemJson(sharedId, "ABSORB_FAILURE") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 2));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(sharedId);
        server.verify();
    }

    @Test
    void toleratesCaseVariationsInReturnedEffects() {
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        String items = "[" + itemJson(item1, "  boost_xp  ") + ","
                + itemJson(item2, "BOOST_XP") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("BOOST_XP"), 2));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(item1);
        server.verify();
    }

    @Test
    void tolerantFilteringAllowsPassingMaxItemsPolicyWhenDuplicatesAreReduced() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        String items = "[" + itemJson(first, "ABSORB_FAILURE") + ","
                + itemJson(second, "ABSORB_FAILURE") + ","
                + itemJson(third, "ABSORB_FAILURE") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("ABSORB_FAILURE"), 1));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(first);
        assertThat(outcome.reservedItems()).hasSize(1);
        server.verify();
    }

    @Test
    void preservesBlankOrNullEffectsWhenReturnedByUpstream() {
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        String items = "[" + itemJson(item1, "") + ","
                + itemJson(item2, "   ") + "]";

        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of(), null));

        var outcome = client.reserve(input);
        assertThat(itemIds(outcome)).containsExactly(item1, item2);
        server.verify();
    }

    @Test
    void sendsPinnedSelectionAndGenerationAndAcceptsTheExactEcho() {
        server.expect(requestTo(reservationUrl()))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.pinned_item_instance_ids[0]").value(item.toString()))
                .andExpect(jsonPath("$.reservation_generation").value(4))
                .andRespond(withSuccess(response("[" + itemJson() + "]", 4, true),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(ChallengeType.PRACTICAL, false);

        assertThat(itemIds(client.reserve(input, List.of(item), 4))).containsExactly(item);
        server.verify();
    }

    @Test
    void rejectsAPinnedAnswerWhoseGenerationDoesNotEcho() {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + itemJson() + "]", 3, true),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(ChallengeType.PRACTICAL, false);

        assertThatThrownBy(() -> client.reserve(input, List.of(item), 4))
                .isInstanceOf(AccountingReservationRejectedException.class)
                .hasMessageContaining("RESERVATION_GENERATION_MISMATCH");
        server.verify();
    }

    @Test
    void rejectsAPinnedAnswerThatDoesNotProveTheExactSelection() {
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + itemJson() + "]", 4, false),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(ChallengeType.PRACTICAL, false);

        assertThatThrownBy(() -> client.reserve(input, List.of(item), 4))
                .isInstanceOf(AccountingReservationRejectedException.class)
                .hasMessageContaining("PINNED_SELECTION_NOT_APPLIED");
        server.verify();
    }

    @Test
    void postsReleaseWithTheDurableKeyAndRound() {
        UUID releaseKey = UUID.randomUUID();
        server.expect(requestTo(reservationUrl() + "/attempts/" + attemptId + "/release"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.attempt_id").value(attemptId.toString()))
                .andExpect(jsonPath("$.student_id").value(student.toString()))
                .andExpect(jsonPath("$.release_key").value(releaseKey.toString()))
                .andExpect(jsonPath("$.reservation_generation").value(5))
                .andRespond(withSuccess("{\"attempt_id\":\"" + attemptId
                        + "\",\"released_life_hold\":true,\"released_item_instance_ids\":[\""
                        + item + "\"],\"already_released\":false,\"reservation_generation\":5}",
                        MediaType.APPLICATION_JSON));

        var release = client.release(attempt(ChallengeType.PRACTICAL, true), 5, releaseKey);

        assertThat(release.attemptId()).isEqualTo(attemptId);
        assertThat(release.reservationGeneration()).isEqualTo(5);
        assertThat(release.alreadyReleased()).isFalse();
        server.verify();
    }

    @Test
    void legacyReleaseRefusalRequiresReconciliation() {
        server.expect(requestTo(reservationUrl() + "/attempts/" + attemptId + "/release"))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .body(rejection("RESERVATION_RECONCILIATION_REQUIRED")));

        assertThatThrownBy(() -> client.release(attempt(ChallengeType.PRACTICAL, true), 1, UUID.randomUUID()))
                .isInstanceOf(AccountingReconciliationRequiredException.class);
        server.verify();
    }

    @Test
    void rejectsAReleaseAnswerForAnotherRound() {
        UUID releaseKey = UUID.randomUUID();
        server.expect(requestTo(reservationUrl() + "/attempts/" + attemptId + "/release"))
                .andRespond(withSuccess("{\"attempt_id\":\"" + attemptId
                        + "\",\"released_life_hold\":false,\"released_item_instance_ids\":[],"
                        + "\"already_released\":true,\"reservation_generation\":6}",
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(ChallengeType.PRACTICAL, false);

        assertThatThrownBy(() -> client.release(input, 5, releaseKey))
                .isInstanceOf(AccountingReservationException.class)
                .hasMessageContaining("release");
        server.verify();
    }

    @Test
    void usesOrganizationScopedTokenWhenOrganizationIsPresent() {
        UUID orgId = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        MockRestServiceServer orgServer = MockRestServiceServer.bindTo(builder).build();
        GatewayServiceTokenProvider orgTokens = Mockito.mock(GatewayServiceTokenProvider.class);
        when(orgTokens.tokenFor("accounting-service", "accounting.reservation.write", orgId))
                .thenReturn("org-token");
        GatewayChallengeReservationClient orgClient = new GatewayChallengeReservationClient(
                builder.build(), orgTokens, PATH, "accounting-service", "accounting.reservation.write");
        orgServer.expect(requestTo(reservationUrl()))
                .andExpect(header("Authorization", "Bearer org-token"))
                .andRespond(withSuccess(response("[]"), MediaType.APPLICATION_JSON));

        ReservationInput input = new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, ItemReservationPolicy.disabled(), false, orgId);
        orgClient.reserve(input);

        orgServer.verify();
    }

    @Test
    void rejectsPinnedSelectionWhenReservedItemsDoNotMatchPinnedIds() {
        UUID otherItem = UUID.randomUUID();
        server.expect(requestTo(reservationUrl()))
                .andRespond(withSuccess(response("[" + itemJson(otherItem, "SCORE") + "]", 4, true),
                        MediaType.APPLICATION_JSON));

        ReservationInput input = attempt(new ItemReservationPolicy(true, List.of("SCORE"), 1));

        assertThatThrownBy(() -> client.reserve(input, List.of(item), 4))
                .isInstanceOf(AccountingReservationRejectedException.class)
                .hasMessageContaining("PINNED_SELECTION_MISMATCH");
        server.verify();
    }

    @Test
    void releaseMapsNonReconciliationConflictToReleaseFailed() {
        server.expect(requestTo(releaseUrl()))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(rejection("OTHER_CONFLICT")));

        assertUnavailable(() -> client.release(attempt(ChallengeType.PRACTICAL, true), 5, UUID.randomUUID()),
                RELEASE_FAILED);
        server.verify();
    }

    @Test
    void releaseMapsTransportTimeoutToReleaseFailed() {
        server.expect(requestTo(releaseUrl()))
                .andRespond(withException(new SocketTimeoutException("timeout")));

        assertUnavailable(() -> client.release(attempt(ChallengeType.PRACTICAL, true), 5, UUID.randomUUID()),
                RELEASE_FAILED);
        server.verify();
    }

    @Test
    void releaseMapsTokenFailureToReleaseFailed() {
        GatewayChallengeReservationClient failingClient = clientWithFailingToken();

        assertUnavailable(
                () -> failingClient.release(attempt(ChallengeType.PRACTICAL, true), 5, UUID.randomUUID()),
                RELEASE_FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "{\"attempt_id\":\"00000000-0000-0000-0000-000000000000\","
                    + "\"released_life_hold\":false,\"released_item_instance_ids\":[],"
                    + "\"already_released\":true,\"reservation_generation\":5}"})
    void releaseRejectsEmptyOrMismatchedAttemptResponse(String body) {
        server.expect(requestTo(releaseUrl()))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.release(attempt(ChallengeType.PRACTICAL, false), 5, UUID.randomUUID()))
                .isInstanceOfSatisfying(AccountingReservationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("ACCOUNTING_RESERVATION_INVALID");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });
        server.verify();
    }

    @Test
    void challengeReservationClientDefaultMethodsDelegateAndFailClosed() {
        ReservationOutcome expected = new ReservationOutcome("hold-1", List.of());
        ChallengeReservationClient minimal = input -> expected;
        ReservationInput input = attempt(ChallengeType.THEORETICAL, false);

        assertThat(minimal.reserve(input, List.of(item))).isSameAs(expected);
        assertThat(minimal.reserve(input, List.of(item), 1)).isSameAs(expected);
        assertThatThrownBy(() -> minimal.release(input, 1, UUID.randomUUID()))
                .isInstanceOfSatisfying(AccountingReservationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("ACCOUNTING_RELEASE_UNSUPPORTED");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    private String reservationUrl() {
        return "http://gateway/api/accounting/courses/" + course + "/challenge-reservations";
    }

    private String releaseUrl() {
        return reservationUrl() + "/attempts/" + attemptId + "/release";
    }

    private static GatewayChallengeReservationClient clientWithFailingToken() {
        GatewayServiceTokenProvider failingTokens = Mockito.mock(GatewayServiceTokenProvider.class);
        when(failingTokens.tokenFor("accounting-service", "accounting.reservation.write"))
                .thenThrow(new ServiceTokenUnavailableException("token down"));
        return new GatewayChallengeReservationClient(RestClient.builder().baseUrl("http://gateway").build(),
                failingTokens, PATH, "accounting-service", "accounting.reservation.write");
    }

    private static void assertUnavailable(ThrowingCallable call, String expectedCode) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(AccountingReservationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(expectedCode);
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    private static String rejection(String reason) {
        return "{\"reason\":\"" + reason + "\",\"message\":\"Accounting refused the reservation\"}";
    }

    private ReservationInput attempt(ChallengeType contentType, boolean lifeAtStake) {
        return new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL, contentType, lifeAtStake);
    }

    private ReservationInput attempt(ItemReservationPolicy policy) {
        return new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, policy);
    }

    private String itemJson() {
        return itemJson(item, "SCORE");
    }

    private String itemJson(UUID id, String effect) {
        return "{\"item_instance_id\":\"" + id + "\",\"effect\":\"" + effect + "\",\"multiplier\":1.75}";
    }

    private String response(String items) {
        return response(items, null, null);
    }

    private String response(String items, Integer generation, Boolean pinnedApplied) {
        return "{\"life_hold_id\":\"" + UUID.randomUUID() + "\",\"student_id\":\"" + student
                + "\",\"course_id\":\"" + course + "\",\"challenge_id\":\"" + attemptId
                + "\",\"reserved_items\":" + items
                + (generation == null ? "" : ",\"reservation_generation\":" + generation)
                + (pinnedApplied == null ? "" : ",\"pinned_selection_applied\":" + pinnedApplied) + "}";
    }

    private static List<UUID> itemIds(ReservationOutcome outcome) {
        return outcome.reservedItems().stream()
                .map(ReservedItem::itemInstanceId)
                .filter(Objects::nonNull)
                .toList();
    }
}
