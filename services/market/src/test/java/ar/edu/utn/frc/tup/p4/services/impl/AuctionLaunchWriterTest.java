package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Aggregate construction and persistence boundary of direct launch. */
@ExtendWith(MockitoExtension.class)
class AuctionLaunchWriterTest {

    @Mock private AuctionLaunchValidator validator;
    @Mock private AuctionRepository auctions;
    @Mock private AuctionNoticePublisher notices;

    @Test
    void createOpensFrozenSingleLotAndFlushesWithoutOffer() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
        AuctionItemSnapshot lot = AuctionItemSnapshot.builder().templateId("shield")
                .itemType(ItemType.SHIELD).itemName("Shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).iconShape(2).iconVariant("default").build();
        AuctionLaunchDto request = AuctionLaunchDto.builder()
                .lot(JsonMapper.builder().build().createObjectNode().put("template_id", "shield"))
                .mode(AuctionMode.VISIBLE)
                .durationMinutes(60).finalPhaseMinutes(5).minIncrement(BigDecimal.ONE)
                .baseAmount(BigDecimal.TEN).build();
        when(validator.resolve(any(), any(), any())).thenReturn(lot);
        when(auctions.saveAndFlush(any())).thenAnswer(invocation -> {
            AuctionEntity entity = invocation.getArgument(0);
            ReflectionTestUtils.invokeMethod(entity, "beforeInsert");
            return entity;
        });

        AuctionResponseDto response = new AuctionLaunchWriter(validator, auctions, clock, notices)
                .create(TestOrganizations.ORG_A, "course-1", "prof-1", request);

        assertThat(response.getStatus()).isEqualTo(AuctionStatus.OPEN);
        assertThat(response.getStartsAt()).isEqualTo(LocalDateTime.parse("2026-10-19T12:00:00"));
        assertThat(response.getEndsAt()).isEqualTo(LocalDateTime.parse("2026-10-19T13:00:00"));
        assertThat(response.isSnapshotFrozen()).isTrue();
        assertThat(response.getSourceCatalogOfferId()).isNull();
        assertThat(response.getLot().getConfiguration().getCharges()).isEqualTo(2);
        assertThat(JsonMapper.builder().build().valueToTree(response).get("lot").get("icon_shape").asInt())
                .isEqualTo(2);
        assertThat(response.getLot().getIconVariant()).isEqualTo("default");
        assertThat(response.getDurationMinutes()).isEqualTo(60);
        assertThat(response.getVersion()).isNull();
        verify(auctions).saveAndFlush(org.mockito.ArgumentMatchers.<AuctionEntity>argThat(
                saved -> Integer.valueOf(60).equals(saved.getDurationMinutes())));
    }
}
