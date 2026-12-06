package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Contract for a resolved unit lot without a catalog offer. */
class AuctionItemSnapshotTest {

    @Test
    void fromTemplate_should_resolveCompleteUnitLot_withoutOffer() {
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId("shield-base").itemType(ItemType.SHIELD)
                .name("Resolved shield").description("One shield")
                .defaultCoinPrice(500).defaultCharges(3)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .defaultUsableInExams(false)
                .build();

        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromTemplate(template);

        snapshot.requireComplete();
        assertThat(snapshot.getTemplateId()).isEqualTo("shield-base");
        assertThat(snapshot.getItemName()).isEqualTo("Resolved shield");
        assertThat(snapshot.getCharges()).isEqualTo(3);
        assertThat(snapshot.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(snapshot.getIconShape()).isEqualTo(3);
        assertThat(snapshot.getIconVariant()).isEqualTo("default");
        assertThat(snapshot.getClass().getDeclaredFields())
                .noneMatch(field -> field.getName().matches("sourceOfferId|price|stock|quantity"));

        template.setName("Edited shield");
        template.setDefaultCharges(9);
        assertThat(snapshot.getItemName()).isEqualTo("Resolved shield");
        assertThat(snapshot.getCharges()).isEqualTo(3);
    }

    @Test
    void fromOffer_should_copyTheOfferIcon_and_keepItAfterTheOfferIsEdited() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .templateId("shield-base").itemType(ItemType.SHIELD).customName("Shield").charges(1)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false)
                .iconShape(3).iconVariant("amber").build();

        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromOffer(offer);
        offer.setIconShape(1);
        offer.setIconVariant("azure");

        assertThat(snapshot.getIconShape()).isEqualTo(3);
        assertThat(snapshot.getIconVariant()).isEqualTo("amber");
    }

    @Test
    void fromTemplate_should_copyFinalResolvedOverrides_notOnlyDefaults() {
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId("shield-base").itemType(ItemType.SHIELD)
                .name("Default shield").defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .defaultUsableInExams(false)
                .build();
        AuctionItemSnapshot resolved = AuctionItemSnapshot.builder()
                .itemName("Auction shield").charges(5)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false).build();

        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromTemplate(template, resolved);

        assertThat(snapshot.getTemplateId()).isEqualTo("shield-base");
        assertThat(snapshot.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(snapshot.getItemName()).isEqualTo("Auction shield");
        assertThat(snapshot.getCharges()).isEqualTo(5);
        assertThat(snapshot.getIconShape()).isEqualTo(4);
        assertThat(snapshot.getIconVariant()).isEqualTo("default");
    }

    @Test
    void fromTemplate_should_keepThePickedIcon_overTheDerivedOne() {
        BaseTemplateEntity template = BaseTemplateEntity.builder()
                .templateId("shield-base").itemType(ItemType.SHIELD)
                .name("Default shield").defaultCharges(2)
                .defaultApplicableChallenges(ChallengeApplicability.ALL)
                .defaultUsableInExams(false)
                .build();
        AuctionItemSnapshot resolved = AuctionItemSnapshot.builder()
                .itemName("Auction shield").charges(5)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(false)
                .iconShape(2).iconVariant("crimson").build();

        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromTemplate(template, resolved);

        assertThat(snapshot.getIconShape()).isEqualTo(2);
        assertThat(snapshot.getIconVariant()).isEqualTo("crimson");
    }
}
