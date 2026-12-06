package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Mapping and wire shape of the single-auction read (US-8397 / Task-12134). */
@DisplayName("AuctionDetailDto: mapping and snake_case wire shape")
class AuctionDetailDtoTest {

    /** Plain mapper, the same the REST layer uses (explicit property names, no strategy). */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("from() keeps the listing fields and carries the given result block")
    void from_should_keepTheListingFields_andReserveANullResult() {
        AuctionEntity auction = auction(AuctionStatus.CANCELLED, AuctionMode.VISIBLE);

        AuctionDetailDto detail = AuctionDetailDto.from(auction, null, null, null);

        assertThat(detail.getId()).isEqualTo(auction.getId());
        assertThat(detail.getCourseId()).isEqualTo("course-1");
        assertThat(detail.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        assertThat(detail.getMode()).isEqualTo(AuctionMode.VISIBLE);
        assertThat(detail.getBaseAmount()).isEqualByComparingTo("10");
        assertThat(detail.getMinIncrement()).isEqualByComparingTo("1");
        assertThat(detail.isLosingBidsPay()).isTrue();
        assertThat(detail.isAllowRebidAfterWithdrawal()).isTrue();
        assertThat(detail.getLot().getTemplateId()).isEqualTo("shield");
        assertThat(detail.getBestBid()).isNull();
        assertThat(detail.getInFinalPhase()).isNull();
        assertThat(detail.getResult()).isNull();
    }

    @Test
    @DisplayName("serializes result as an explicit null and hides an absent best offer")
    void wire_should_carryANullResult_andOmitAnAbsentBestBid() {
        AuctionDetailDto detail = AuctionDetailDto.from(auction(AuctionStatus.MARKED_DESERTED,
                AuctionMode.VISIBLE), null, null, null);

        JsonNode json = MAPPER.valueToTree(detail);

        assertThat(json.get("status").asString()).isEqualTo("MARKED_DESERTED");
        assertThat(json.has("result")).isTrue();
        assertThat(json.get("result").isNull()).isTrue();
        assertThat(json.has("best_bid")).isFalse();
        assertThat(json.has("in_final_phase")).isTrue();
        assertThat(json.get("course_id").asString()).isEqualTo("course-1");
        assertThat(json.get("losing_bids_pay").asBoolean()).isTrue();
        assertThat(json.get("allow_rebid_after_withdrawal").asBoolean()).isTrue();
        assertThat(json.get("ends_at").asString()).isEqualTo("2026-10-19T14:00:00");
    }

    @Test
    @DisplayName("serializes the open-listing facts it receives unchanged")
    void wire_should_carryTheOpenListingFacts_whenGiven() {
        AuctionDetailDto detail = AuctionDetailDto.from(auction(AuctionStatus.OPEN, AuctionMode.VISIBLE),
                NullNode.getInstance(), Boolean.FALSE, null);

        JsonNode json = MAPPER.valueToTree(detail);

        assertThat(json.has("best_bid")).isTrue();
        assertThat(json.get("best_bid").isNull()).isTrue();
        assertThat(json.get("in_final_phase").asBoolean()).isFalse();
        assertThat(json.get("result").isNull()).isTrue();
    }

    @Test
    @DisplayName("serializes a result in snake_case and omits the fields the viewer may not see")
    void wire_should_serializeTheResultInSnakeCase_withoutAbsentFields() {
        AuctionResultDto result = AuctionResultDto.builder().state(AuctionResultState.CLOSING)
                .outcome(AuctionResultOutcome.WON).finalAmount(new BigDecimal("50.00"))
                .chargeStatus(AuctionResultStepStatus.CONFIRMED).deliveryStatus(AuctionResultStepStatus.IN_PROGRESS)
                .build();

        JsonNode json = MAPPER.valueToTree(AuctionDetailDto.from(auction(AuctionStatus.CREDITING_ITEM,
                AuctionMode.VISIBLE), null, null, result));

        JsonNode node = json.get("result");
        assertThat(node.get("state").asString()).isEqualTo("CLOSING");
        assertThat(node.get("outcome").asString()).isEqualTo("WON");
        assertThat(node.get("final_amount").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(node.get("charge_status").asString()).isEqualTo("CONFIRMED");
        assertThat(node.get("delivery_status").asString()).isEqualTo("IN_PROGRESS");
        assertThat(node.propertyNames()).containsExactlyInAnyOrder("state", "outcome", "final_amount",
                "charge_status", "delivery_status");
    }

    @Test
    @DisplayName("serializes the staff steps without holds, events or retry data")
    void wire_should_serializeTheStaffSteps() {
        AuctionResultDto result = AuctionResultDto.builder().state(AuctionResultState.COMPLETE).winnerBidId(7L)
                .winnerStudentId("student-1").finalAmount(BigDecimal.TEN)
                .steps(List.of(new AuctionResultStepDto(AuctionSettlementStepType.LOSER_RELEASE,
                        AuctionResultStepStatus.FAILED)))
                .build();

        JsonNode node = MAPPER.valueToTree(result);

        assertThat(node.get("winner_bid_id").asLong()).isEqualTo(7L);
        assertThat(node.get("winner_student_id").asString()).isEqualTo("student-1");
        JsonNode step = node.get("steps").get(0);
        assertThat(step.propertyNames()).containsExactlyInAnyOrder("step_type", "status");
        assertThat(step.get("step_type").asString()).isEqualTo("LOSER_RELEASE");
        assertThat(step.get("status").asString()).isEqualTo("FAILED");
    }

    /**
     * Builds a persisted-looking auction in the given state.
     *
     * @param status lifecycle state
     * @param mode   bidding mode
     * @return the aggregate
     */
    private static AuctionEntity auction(AuctionStatus status, AuctionMode mode) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831"));
        auction.setCourseId("course-1");
        auction.setCreatedBy("prof-1");
        auction.setStatus(status);
        auction.setMode(mode);
        auction.setStartsAt(LocalDateTime.parse("2026-10-19T12:00:00"));
        auction.setEndsAt(LocalDateTime.parse("2026-10-19T14:00:00"));
        auction.setFinalPhaseMinutes(5);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        auction.setLosingBidsPay(true);
        auction.setAllowRebidAfterWithdrawal(true);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Shield").charges(2).applicableChallenges(ChallengeApplicability.ALL).build());
        return auction;
    }
}
