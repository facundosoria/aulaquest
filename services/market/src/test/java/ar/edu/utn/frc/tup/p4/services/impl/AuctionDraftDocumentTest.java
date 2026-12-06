package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class AuctionDraftDocumentTest {

    private static AuctionEntity auctionWithShield(int charges, int shape, String variant) {
        AuctionEntity auction = new AuctionEntity();
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("shield").itemType(ItemType.SHIELD)
                .itemName("Escudo").charges(charges).iconShape(shape).iconVariant(variant).build());
        return auction;
    }

    @Test
    void rebuildsALotCopiedFromAnOffer_asThatOffer_withItsNameAndDescription() {
        AuctionEntity auction = auctionWithShield(2, 3, "azure");
        auction.setSourceOfferId(42L);
        auction.setItemSnapshot(auction.getItemSnapshot().toBuilder().itemDescription("Del final").build());

        JsonNode document = AuctionDraftDocument.of(auction);
        JsonNode lot = document.get(AuctionDraftDocument.LOT_FIELD);

        assertThat(lot.get("source_offer_id").asLong()).isEqualTo(42L);
        assertThat(lot.get("name").asText()).isEqualTo("Escudo");
        assertThat(lot.get("description").asText()).isEqualTo("Del final");
        assertThat(lot.has(AuctionDraftDocument.TEMPLATE_FIELD)).isFalse();
        assertThat(lot.has("configuration")).isFalse();
        assertThat(lot.has(ItemIconRules.FIELD_SHAPE)).isFalse();
        assertThat(document.has("source_offer_id")).isFalse();
    }

    @Test
    void dropsTheOverridesOfTheLot_when_thePatchPicksAnotherOffer() {
        AuctionEntity auction = auctionWithShield(2, 3, "azure");
        auction.setSourceOfferId(42L);
        ObjectNode patch = JsonNodeFactory.instance.objectNode();
        patch.set(AuctionDraftDocument.LOT_FIELD, JsonNodeFactory.instance.objectNode().put("source_offer_id", 43L));

        JsonNode lot = AuctionDraftDocument.applyPatch(auction, patch).get(AuctionDraftDocument.LOT_FIELD);

        assertThat(lot.get("source_offer_id").asLong()).isEqualTo(43L);
        assertThat(lot.has("name")).isFalse();
    }

    @Test
    void keepsThePickedIconWhenTheLotIsPatched() {
        ObjectNode lotPatch = JsonNodeFactory.instance.objectNode().put("name", "Nuevo");
        ObjectNode patch = JsonNodeFactory.instance.objectNode();
        patch.set(AuctionDraftDocument.LOT_FIELD, lotPatch);

        JsonNode lot = AuctionDraftDocument.applyPatch(auctionWithShield(2, 3, "azure"), patch)
                .get(AuctionDraftDocument.LOT_FIELD);

        assertThat(lot.get("name").asText()).isEqualTo("Nuevo");
        assertThat(lot.get(ItemIconRules.FIELD_SHAPE).asInt()).isEqualTo(3);
        assertThat(lot.get(ItemIconRules.FIELD_VARIANT).asText()).isEqualTo("azure");
    }

    @Test
    void keepsTheBoostScopeAndExamEligibilityInTheDraft() {
        AuctionEntity auction = new AuctionEntity();
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("boost").itemType(ItemType.BOOST_XP)
                .itemName("Boost").multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL).durationMinutes(30)
                .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).usableInExams(false).build());

        JsonNode configuration = AuctionDraftDocument.of(auction).get(AuctionDraftDocument.LOT_FIELD)
                .get("configuration");

        assertThat(configuration.get("applicable_challenges").asText()).isEqualTo("THEORETICAL_ONLY");
        assertThat(configuration.get("usable_in_exams").asBoolean(true)).isFalse();
    }

    @Test
    void leavesAMissingBoostScopeOutOfTheDraft() {
        AuctionEntity auction = new AuctionEntity();
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("boost").itemType(ItemType.BOOST_COINS)
                .itemName("Boost").multiplier(new BigDecimal("2.00")).boostMode(BoostMode.TTL).durationMinutes(30)
                .build());

        JsonNode configuration = AuctionDraftDocument.of(auction).get(AuctionDraftDocument.LOT_FIELD)
                .get("configuration");

        assertThat(configuration.has("applicable_challenges")).isFalse();
        assertThat(configuration.has("usable_in_exams")).isFalse();
    }

    @Test
    void leavesTheDerivedIconOutSoItFollowsTheConfiguration() {
        JsonNode lot = AuctionDraftDocument.of(auctionWithShield(2, 2, "default"))
                .get(AuctionDraftDocument.LOT_FIELD);

        assertThat(lot.has(ItemIconRules.FIELD_SHAPE)).isFalse();
        assertThat(lot.has(ItemIconRules.FIELD_VARIANT)).isFalse();
    }
}
