package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Mechanics of {@code ITEM_CONFIRMED} from an item configuration, shared by the direct purchase and
 * the chest prize (US-12004 T04 / Task #12019).
 */
class ItemConfirmedMechanicsTest {

    private static ItemConfirmedPayloadDto apply(AuctionItemSnapshot copy) {
        return ItemConfirmedMechanics.withMechanics(
                ItemConfirmedPayloadDto.builder().studentId("student-1").courseId("COURSE_PROG4_2026")
                        .orderId("8b5a3f8e-2a43-4a7b-9b1e-0d6f7c1d2e3f").catalogItemId("TPL-1").itemName("Item")
                        .itemType(copy.getItemType()).effect("EFFECT").build(), copy);
    }

    @Test
    @DisplayName("A shield sends its charges and scope, and nothing of a boost")
    void shield_should_sendChargesAndScope() {
        ItemConfirmedPayloadDto payload = apply(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD).charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).usableInExams(true).build());

        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.usableInExams()).isTrue();
        assertThat(payload.multiplier()).isNull();
        assertThat(payload.durationMinutes()).isNull();
    }

    @Test
    @DisplayName("Shield challenge scope and exam eligibility are independent")
    void shield_should_sendAllScopeAndExamEligibilityCombinations() {
        for (ChallengeApplicability scope : ChallengeApplicability.values()) {
            for (boolean usableInExams : List.of(false, true)) {
                ItemConfirmedPayloadDto payload = apply(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD)
                        .charges(2).applicableChallenges(scope).usableInExams(usableInExams).build());

                assertThat(payload.applicableChallengeScope()).isEqualTo(scope);
                assertThat(payload.usableInExams()).isEqualTo(usableInExams);
            }
        }
    }

    @Test
    @DisplayName("A per-exam boost sends its attempts as max charges and its mechanics")
    void perExamBoost_should_sendAttempts() {
        ItemConfirmedPayloadDto payload = apply(AuctionItemSnapshot.builder().itemType(ItemType.BOOST_XP)
                .boostMode(BoostMode.PER_EXAM).attempts(2).multiplier(new BigDecimal("1.50"))
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME).build());

        assertThat(payload.maxCharges()).isEqualTo(2);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.50");
        assertThat(payload.consumptionRule()).isEqualTo(ConsumptionRule.ALWAYS_CONSUME);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.usableInExams()).isTrue();
    }

    @Test
    @DisplayName("A boost sends the scope and exam eligibility the professor chose")
    void boost_should_sendItsScopeAndExamEligibility() {
        for (ChallengeApplicability scope : ChallengeApplicability.values()) {
            for (boolean usableInExams : List.of(false, true)) {
                ItemConfirmedPayloadDto payload = apply(AuctionItemSnapshot.builder().itemType(ItemType.BOOST_COINS)
                        .boostMode(BoostMode.TTL).durationMinutes(30).multiplier(new BigDecimal("2.00"))
                        .applicableChallenges(scope).usableInExams(usableInExams).build());

                assertThat(payload.applicableChallengeScope()).isEqualTo(scope);
                assertThat(payload.usableInExams()).isEqualTo(usableInExams);
            }
        }
    }

    @Test
    @DisplayName("A TTL boost sends its duration and no max charges")
    void ttlBoost_should_sendDurationWithoutCharges() {
        ItemConfirmedPayloadDto payload = apply(AuctionItemSnapshot.builder().itemType(ItemType.BOOST_COINS)
                .boostMode(BoostMode.TTL).attempts(4).durationMinutes(60).multiplier(new BigDecimal("2.00")).build());

        assertThat(payload.maxCharges()).isNull();
        assertThat(payload.durationMinutes()).isEqualTo(60);
        assertThat(payload.multiplier()).isEqualByComparingTo("2.00");
    }

    @Test
    @DisplayName("A life has no ITEM_CONFIRMED mechanics")
    void life_should_beRejected() {
        assertThatThrownBy(() -> apply(AuctionItemSnapshot.builder().itemType(ItemType.LIFE).livesGranted(1).build()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("LIFE");
    }
}
