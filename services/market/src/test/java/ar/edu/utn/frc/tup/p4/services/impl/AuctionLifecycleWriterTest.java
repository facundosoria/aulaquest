package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionOfferTypeNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionStateConflictException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionBidReleaser;
import ar.edu.utn.frc.tup.p4.services.AuctionNoticePublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuctionLifecycleWriterTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID AUCTION_ID = UUID.randomUUID();
    private static final String COURSE_ID = "c1";

    @Mock private AuctionRepository auctions;
    @Mock private BaseTemplateRepository templates;
    @Mock private AuctionScheduleValidator scheduleRules;
    @Mock private AuctionBidReleaser releaser;
    @Mock private AuctionNoticePublisher notices;
    @Mock private TtlBoostPolicy ttlBoostPolicy;
    @Mock private AiCreditsPolicy aiCreditsPolicy;

    private AuctionLifecycleWriter writer;

    @BeforeEach
    void setUp() {
        writer = new AuctionLifecycleWriter(auctions, templates, scheduleRules, releaser, notices, ttlBoostPolicy, aiCreditsPolicy);
    }

    private AuctionEntity draftAuction(ItemType itemType) {
        AuctionEntity auction = new AuctionEntity();
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        ReflectionTestUtils.setField(auction, "version", 1L);
        auction.setOrganizationId(ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setDurationMinutes(60);
        auction.setItemSnapshot(AuctionItemSnapshot.builder()
                .itemType(itemType).templateId("tpl-ai-credits").itemName("AI Credits")
                .creditsQuantity(50).build());
        return auction;
    }

    @Test
    void open_whenAiCreditsPolicyRejects_throwsException() {
        AuctionEntity auction = draftAuction(ItemType.AI_CREDITS);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));
        doThrow(new AuctionOfferTypeNotAllowedException("AI credits auctions disabled"))
                .when(aiCreditsPolicy).requireAuctionable(ItemType.AI_CREDITS);

        assertThatThrownBy(() -> writer.open(ORG_A, COURSE_ID, AUCTION_ID, JSON.readTree("{\"version\":1}"), LocalDateTime.now().plusDays(1)))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
    }

    @Test
    void open_whenAiCreditsPolicyAllows_succeeds() {
        AuctionEntity auction = draftAuction(ItemType.AI_CREDITS);
        LocalDateTime now = LocalDateTime.of(2026, 11, 3, 10, 0);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));
        when(templates.findByTemplateIdAndActiveTrueAndDeletedFalse("tpl-ai-credits"))
                .thenReturn(Optional.of(BaseTemplateEntity.builder().templateId("tpl-ai-credits").active(true).build()));
        when(scheduleRules.requireOpenWindow(eq(60), any())).thenReturn(now);
        when(auctions.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        AuctionResponseDto response = writer.open(ORG_A, COURSE_ID, AUCTION_ID, JSON.readTree("{\"version\":1}"), now.plusDays(1));
        assertThat(response).isNotNull();
        assertThat(auction.getStatus()).isEqualTo(AuctionStatus.OPEN);
        verify(notices).opened(auction);
    }

    @Test
    void schedule_whenAiCreditsPolicyRejects_throwsException() {
        AuctionEntity auction = draftAuction(ItemType.AI_CREDITS);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));
        doThrow(new AuctionOfferTypeNotAllowedException("AI credits auctions disabled"))
                .when(aiCreditsPolicy).requireAuctionable(ItemType.AI_CREDITS);

        assertThatThrownBy(() -> writer.schedule(ORG_A, COURSE_ID, AUCTION_ID,
                JSON.readTree("{\"version\":1,\"scheduled_start_at\":\"2026-11-05T10:00:00\"}"), LocalDateTime.now().plusDays(10)))
                .isInstanceOf(AuctionOfferTypeNotAllowedException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "CONFIRMING_LEDGER", "FAILED_SETTLEMENT"})
    void cancel_shouldConflict_whenTheAuctionIsSettling(AuctionStatus status) {
        // Only the cohort archive cancels a settling auction (GitHub #357, Task #14266), never the staff endpoint.
        AuctionEntity auction = draftAuction(ItemType.SHIELD);
        auction.setStatus(status);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));

        assertThatThrownBy(() -> writer.cancel(ORG_A, COURSE_ID, AUCTION_ID, JSON.readTree("{\"version\":1}")))
                .isInstanceOf(AuctionStateConflictException.class);

        assertThat(auction.getStatus()).isEqualTo(status);
        verifyNoInteractions(releaser, notices);
        verify(auctions, never()).saveAndFlush(any());
    }
}
