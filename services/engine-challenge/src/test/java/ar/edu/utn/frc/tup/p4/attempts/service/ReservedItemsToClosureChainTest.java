package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.AttemptClosureEventAssembler;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.GatewayChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationInput;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * Follows the item instances from Accounting's reservation response to the closure event, through
 * the three real steps in between: the reservation client filter, the attempt row
 * ({@code used_items}) and the event assembler (issue #454). An instance that Accounting reserved
 * and the engine keeps must come back in {@code active_item}; one the engine discards on purpose
 * (a second item of the same effect) must not, so Accounting returns it unspent.
 */
@DisplayName("Reserved items -> used_items -> active_item (issue #454)")
class ReservedItemsToClosureChainTest {

    private static final String PATH = "/api/accounting/courses/{courseId}/challenge-reservations";

    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID attemptId = UUID.randomUUID();
    private final AttemptClosureEventAssembler assembler =
            new AttemptClosureEventAssembler(new AttemptRewardRules(), Clock.systemUTC());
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

    // ---------------------------------------------------------------- one item per effect

    @ParameterizedTest(name = "Accounting effect {0}, verdict {1}")
    @CsvSource({
        "ABSORB_FAILURE, PASSED", "ABSORB_FAILURE, FAILED",
        "BOOST_COINS, PASSED", "BOOST_COINS, FAILED",
        "BOOST_XP, PASSED", "BOOST_XP, FAILED",
        "COIN_MULTIPLIER, PASSED", "COIN_MULTIPLIER, FAILED",
        "XP_MULTIPLIER, PASSED", "XP_MULTIPLIER, FAILED",
        "SHIELD, PASSED", "SHIELD, FAILED",
        "boost_coins, PASSED", "Absorb_Failure, FAILED"
    })
    @DisplayName("a single reserved instance of any effect reaches active_item")
    void singleInstanceOfAnyEffectReachesTheEvent(String effect, AcademicResultStatus verdict) {
        UUID id = UUID.randomUUID();

        List<String> active = chain(ItemReservationPolicy.unrestricted(), verdict, item(id, effect));

        assertThat(active).containsExactly(id.toString());
    }

    // ---------------------------------------------------------------- several items

    static Stream<Arguments> loadouts() {
        return Stream.of(
                Arguments.of(List.of("ABSORB_FAILURE", "BOOST_COINS")),
                Arguments.of(List.of("ABSORB_FAILURE", "BOOST_XP")),
                Arguments.of(List.of("BOOST_COINS", "BOOST_XP")),
                Arguments.of(List.of("ABSORB_FAILURE", "BOOST_COINS", "BOOST_XP")),
                Arguments.of(List.of("BOOST_XP", "BOOST_COINS", "ABSORB_FAILURE")),
                Arguments.of(List.of("COIN_MULTIPLIER", "XP_MULTIPLIER")),
                Arguments.of(List.of("ABSORB_FAILURE", "COIN_MULTIPLIER", "XP_MULTIPLIER")));
    }

    @ParameterizedTest(name = "effects {0}")
    @MethodSource("loadouts")
    @DisplayName("distinct effects are all kept, in Accounting's order, for passed and failed attempts")
    void distinctEffectsAreAllKept(List<String> effects) {
        for (AcademicResultStatus verdict : List.of(AcademicResultStatus.PASSED, AcademicResultStatus.FAILED)) {
            setUp();
            List<UUID> ids = effects.stream().map(effect -> UUID.randomUUID()).toList();
            String[] json = new String[effects.size()];
            for (int i = 0; i < effects.size(); i++) {
                json[i] = item(ids.get(i), effects.get(i));
            }

            List<String> active = chain(ItemReservationPolicy.unrestricted(), verdict, json);

            assertThat(active).as("verdict %s", verdict)
                    .containsExactlyElementsOf(ids.stream().map(UUID::toString).toList());
        }
    }

    // ---------------------------------------------------------------- discarded on purpose

    @ParameterizedTest(name = "{0} then {1}")
    @CsvSource({
        "ABSORB_FAILURE, ABSORB_FAILURE",
        "SHIELD, ABSORB_FAILURE",
        "ABSORB_FAILURE, SHIELD",
        "BOOST_COINS, BOOST_COINS",
        "BOOST_XP, boost_xp",
        "XP_MULTIPLIER, XP_MULTIPLIER"
    })
    @DisplayName("a second instance of the same effect is not spent: only the first reaches the event")
    void secondInstanceOfTheSameEffectIsNotSpent(String first, String second) {
        UUID kept = UUID.randomUUID();
        UUID discarded = UUID.randomUUID();

        List<String> active = chain(ItemReservationPolicy.unrestricted(), AcademicResultStatus.PASSED,
                item(kept, first), item(discarded, second));

        assertThat(active).containsExactly(kept.toString()).doesNotContain(discarded.toString());
    }

    @Test
    @DisplayName("interleaved duplicates keep the first instance of each effect")
    void interleavedDuplicatesKeepTheFirstOfEach() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();

        List<String> active = chain(ItemReservationPolicy.unrestricted(), AcademicResultStatus.FAILED,
                item(shield, "ABSORB_FAILURE"), item(coins, "BOOST_COINS"),
                item(UUID.randomUUID(), "ABSORB_FAILURE"), item(xp, "BOOST_XP"),
                item(UUID.randomUUID(), "BOOST_COINS"));

        assertThat(active).containsExactly(shield.toString(), coins.toString(), xp.toString());
    }

    @Test
    @DisplayName("the same instance reported twice is spent once")
    void sameInstanceTwiceIsSpentOnce() {
        UUID id = UUID.randomUUID();

        List<String> active = chain(ItemReservationPolicy.unrestricted(), AcademicResultStatus.PASSED,
                item(id, "BOOST_COINS"), item(id, "BOOST_COINS"));

        assertThat(active).containsExactly(id.toString());
    }

    // ---------------------------------------------------------------- challenge policy

    @ParameterizedTest(name = "allowed {0}, reserved {1}")
    @CsvSource({
        "SHIELD, ABSORB_FAILURE",
        "ABSORB_FAILURE, ABSORB_FAILURE",
        "BOOST_COINS, BOOST_COINS",
        "BOOST_XP, BOOST_XP"
    })
    @DisplayName("an instance allowed by the challenge filter reaches the event")
    void allowedInstanceReachesTheEvent(String allowed, String reserved) {
        UUID id = UUID.randomUUID();

        List<String> active = chain(new ItemReservationPolicy(true, List.of(allowed), 1),
                AcademicResultStatus.PASSED, item(id, reserved));

        assertThat(active).containsExactly(id.toString());
    }

    @ParameterizedTest(name = "allowed {0}, reserved {1}")
    @CsvSource({
        "SHIELD, BOOST_COINS",
        "BOOST_XP, BOOST_COINS",
        "BOOST_COINS, ABSORB_FAILURE"
    })
    @DisplayName("an instance outside the challenge filter fails the opening instead of being lost")
    void instanceOutsideTheFilterFailsTheOpening(String allowed, String reserved) {
        server.expect(requestTo(url()))
                .andRespond(withSuccess(response(item(UUID.randomUUID(), reserved)), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(input(new ItemReservationPolicy(true, List.of(allowed), 1))))
                .isInstanceOf(AccountingReservationException.class);
    }

    @Test
    @DisplayName("more items than the challenge maximum fail the opening instead of being lost")
    void moreItemsThanTheMaximumFailTheOpening() {
        server.expect(requestTo(url()))
                .andRespond(withSuccess(response(item(UUID.randomUUID(), "BOOST_COINS"),
                        item(UUID.randomUUID(), "BOOST_XP")), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(input(new ItemReservationPolicy(true, List.of(), 1))))
                .isInstanceOf(AccountingReservationException.class);
    }

    @Test
    @DisplayName("items disabled on the challenge and an empty reservation send an empty list")
    void disabledItemsSendAnEmptyList() {
        List<String> active = chain(new ItemReservationPolicy(false, List.of(), null), AcademicResultStatus.PASSED);

        assertThat(active).isEmpty();
    }

    @Test
    @DisplayName("an instance reserved although items are disabled fails the opening")
    void reservedInstanceWithItemsDisabledFailsTheOpening() {
        server.expect(requestTo(url()))
                .andRespond(withSuccess(response(item(UUID.randomUUID(), "BOOST_COINS")), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reserve(input(new ItemReservationPolicy(false, List.of(), null))))
                .isInstanceOf(AccountingReservationException.class);
    }

    // ---------------------------------------------------------------- stored row

    @Test
    @DisplayName("the attempt row stores the kept instances and their effects in the same order")
    void attemptRowStoresInstancesAndEffects() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        AttemptEntity attempt = stored(ItemReservationPolicy.unrestricted(),
                item(shield, "SHIELD"), item(coins, "BOOST_COINS"));

        assertThat(attempt.getUsedItems()).isEqualTo(shield + "," + coins);
        assertThat(attempt.getItemEffects()).isEqualTo("ABSORB_FAILURE,BOOST_COINS");
    }

    @Test
    @DisplayName("an empty reservation stores nothing, not an empty string")
    void emptyReservationStoresNull() {
        AttemptEntity attempt = stored(ItemReservationPolicy.unrestricted());

        assertThat(attempt.getUsedItems()).isNull();
        assertThat(attempt.getItemEffects()).isNull();
    }

    @Test
    @DisplayName("a shield from Accounting keeps the life of a failed attempt and is spent")
    void shieldKeepsTheLifeAndIsSpent() {
        UUID shield = UUID.randomUUID();
        AttemptEntity attempt = stored(ItemReservationPolicy.unrestricted(), item(shield, "SHIELD"));
        attempt.setLifeHoldId("hold");

        ChallengeClosureResources resources = close(attempt, AcademicResultStatus.FAILED);

        assertThat(resources.subtractLive()).isFalse();
        assertThat(resources.activeItem()).containsExactly(shield.toString());
    }

    @Test
    @DisplayName("a potion from Accounting does not keep the life of a failed attempt, and is spent")
    void potionDoesNotKeepTheLifeAndIsSpent() {
        UUID potion = UUID.randomUUID();
        AttemptEntity attempt = stored(ItemReservationPolicy.unrestricted(), item(potion, "BOOST_COINS"));
        attempt.setLifeHoldId("hold");

        ChallengeClosureResources resources = close(attempt, AcademicResultStatus.FAILED);

        assertThat(resources.subtractLive()).isTrue();
        assertThat(resources.activeItem()).containsExactly(potion.toString());
    }

    // ---------------------------------------------------------------- helpers

    private List<String> chain(ItemReservationPolicy policy, AcademicResultStatus verdict, String... items) {
        return close(stored(policy, items), verdict).activeItem();
    }

    private AttemptEntity stored(ItemReservationPolicy policy, String... items) {
        server.expect(requestTo(url())).andRespond(withSuccess(response(items), MediaType.APPLICATION_JSON));
        ReservationOutcome outcome = client.reserve(input(policy));
        server.verify();
        AttemptEntity attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .effectiveRetries(0)
                .id(attemptId)
                .studentId(student)
                .courseId(course)
                .challengeId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .startedAt(LocalDateTime.of(2026, 10, 1, 10, 0))
                .completedAt(LocalDateTime.of(2026, 10, 1, 10, 30))
                .build();
        AttemptOpeningTransactions.applyReservedItems(attempt, outcome.reservedItems());
        return attempt;
    }

    private ChallengeClosureResources close(AttemptEntity attempt, AcademicResultStatus verdict) {
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(verdict)
                .score(verdict == AcademicResultStatus.PASSED ? new BigDecimal("90.00") : new BigDecimal("30.00"))
                .build();
        return assembler.completed(attempt, null, null, result).payload().resources();
    }

    private ReservationInput input(ItemReservationPolicy policy) {
        return new ReservationInput(attemptId, student, course, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, policy);
    }

    private String url() {
        return "http://gateway/api/accounting/courses/" + course + "/challenge-reservations";
    }

    private static String item(UUID id, String effect) {
        return "{\"item_instance_id\":\"" + id + "\",\"effect\":\"" + effect + "\",\"multiplier\":1.75}";
    }

    private String response(String... items) {
        List<String> parts = new ArrayList<>(List.of(items));
        return "{\"life_hold_id\":null,\"student_id\":\"" + student
                + "\",\"course_id\":\"" + course + "\",\"challenge_id\":\"" + attemptId
                + "\",\"reserved_items\":[" + parts.stream().collect(Collectors.joining(",")) + "]}";
    }
}
