package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuctionResponseDtoTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void from_aiCreditsAuction_includesCreditsQuantityInSnakeCase() throws Exception {
        UUID id = UUID.randomUUID();
        AuctionEntity entity = new AuctionEntity();
        ReflectionTestUtils.setField(entity, "id", id);
        ReflectionTestUtils.setField(entity, "version", 1L);
        entity.setCourseId("c1");
        entity.setCreatedBy("prof-1");
        entity.setStatus(AuctionStatus.OPEN);
        entity.setMode(AuctionMode.VISIBLE);
        entity.setStartsAt(LocalDateTime.of(2026, 11, 3, 10, 0));
        entity.setEndsAt(LocalDateTime.of(2026, 11, 3, 11, 0));
        entity.setDurationMinutes(60);
        entity.setFinalPhaseMinutes(5);
        entity.setMinIncrement(BigDecimal.ONE);
        entity.setBaseAmount(BigDecimal.TEN);
        entity.setSourceOfferId(42L);
        entity.setItemSnapshot(AuctionItemSnapshot.builder()
                .templateId("tpl-ai-credits")
                .itemName("AI Credits")
                .itemType(ItemType.AI_CREDITS)
                .creditsQuantity(75)
                .iconShape(1)
                .iconVariant("default")
                .build());

        AuctionResponseDto dto = AuctionResponseDto.from(entity);
        assertThat(dto.getLot().getConfiguration().getCreditsQuantity()).isEqualTo(75);

        String json = mapper.writeValueAsString(dto);
        assertThat(json).contains("\"credits_quantity\":75");
    }

    @Test
    void from_should_exposeUsableInExamsForShieldsAndBoostsOnly() throws Exception {
        AuctionItemSnapshot scopedBoost = AuctionItemSnapshot.builder().templateId("coins").itemName("Coins boost")
                .itemType(ItemType.BOOST_COINS).multiplier(new BigDecimal("2.00"))
                .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY).usableInExams(false).build();
        AuctionItemSnapshot shield = AuctionItemSnapshot.builder().templateId("shield").itemName("Shield")
                .itemType(ItemType.SHIELD).charges(2).usableInExams(false).build();
        AuctionItemSnapshot credits = AuctionItemSnapshot.builder().templateId("ai").itemName("AI")
                .itemType(ItemType.AI_CREDITS).creditsQuantity(50).build();

        assertThat(mapper.writeValueAsString(AuctionResponseDto.from(auctionWith(scopedBoost))))
                .contains("\"applicable_challenges\":\"THEORETICAL_ONLY\"").contains("\"usable_in_exams\":false");
        assertThat(mapper.writeValueAsString(AuctionResponseDto.from(auctionWith(shield))))
                .contains("\"usable_in_exams\":false");
        assertThat(mapper.writeValueAsString(AuctionResponseDto.from(auctionWith(credits))))
                .doesNotContain("usable_in_exams");
    }

    private static AuctionEntity auctionWith(AuctionItemSnapshot snapshot) {
        AuctionEntity entity = new AuctionEntity();
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        entity.setCourseId("c1");
        entity.setCreatedBy("prof-1");
        entity.setStatus(AuctionStatus.DRAFT);
        entity.setMode(AuctionMode.VISIBLE);
        entity.setItemSnapshot(snapshot);
        return entity;
    }
}
