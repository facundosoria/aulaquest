package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidHistoryItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidHistoryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionHistorySort;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidHistoryView;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionStaffQueryService: staff auction reads")
class AuctionStaffQueryServiceTest {

    private static final String COURSE_ID = "C1";
    private static final String USER_ID = "prof-1";
    private static final Set<UserRole> ROLES = Set.of(UserRole.PROFESSOR);

    @Mock
    private CourseMembershipService memberships;

    @Mock
    private CourseMarketAvailabilityService market;

    @Mock
    private AuctionRepository auctions;

    @Mock
    private AuctionBidRevisionRepository revisions;

    @Mock
    private CohortStudentNames names;

    @Mock
    private AuctionQueryService listing;

    private AuctionStaffQueryService service;

    @BeforeEach
    void setUp() {
        service = new AuctionStaffQueryService(memberships, market, auctions, revisions, names, listing);
    }

    @Test
    void statusGroups_should_mapTheProfessorScreenGroupsToStates() {
        assertThat(AuctionStaffQueryService.statusesOf(null)).containsExactlyInAnyOrder(AuctionStatus.values());
        assertThat(AuctionStaffQueryService.statusesOf("OPEN")).containsExactly(AuctionStatus.OPEN);
        assertThat(AuctionStaffQueryService.statusesOf("CANCELLED")).containsExactly(AuctionStatus.CANCELLED);
        assertThat(AuctionStaffQueryService.statusesOf("ENDED"))
                .doesNotContain(AuctionStatus.CANCELLED, AuctionStatus.OPEN, AuctionStatus.DRAFT,
                        AuctionStatus.SCHEDULED)
                .contains(AuctionStatus.CLOSED, AuctionStatus.MARKED_DESERTED, AuctionStatus.FAILED_SETTLEMENT);
        assertThatThrownBy(() -> AuctionStaffQueryService.statusesOf("CLOSED"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException.class);
    }

    @Test
    void listForManagement_should_rejectUnknownModeAndSort() {
        assertThatThrownBy(() -> service.listForManagement(ORG_A, COURSE_ID, USER_ID, ROLES,
                new ar.edu.utn.frc.tup.p4.dtos.auction.AuctionManageQuery(0, 20, null, null, "OPEN", null)))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException.class);
        assertThatThrownBy(() -> service.listForManagement(ORG_A, COURSE_ID, USER_ID, ROLES,
                new ar.edu.utn.frc.tup.p4.dtos.auction.AuctionManageQuery(0, 20, "bogus", null, null, null)))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException.class);
    }

    @Test
    void listHistory_should_queryFinishedFirst_withAllHistoryStatuses_byDefault() {
        AuctionEntity entity = sampleAuction(AuctionStatus.CLOSED);
        Page<AuctionEntity> page = new PageImpl<>(List.of(entity), PageRequest.of(0, 20), 1);
        when(auctions.pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 20)))).thenReturn(page);

        PageResponseDto<AuctionResponseDto> result = service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 20, null, null);

        assertThat(result.content()).hasSize(1);
        assertThat(result.content().getFirst().getStatus()).isEqualTo(AuctionStatus.CLOSED);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<AuctionStatus>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(auctions).pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), captor.capture(), eq(PageRequest.of(0, 20)));
        assertThat(captor.getValue()).containsExactlyInAnyOrder(
                AuctionStatus.CANCELLED, AuctionStatus.MARKED_DESERTED,
                AuctionStatus.EVALUATING_WINNER, AuctionStatus.CONFIRMING_LEDGER,
                AuctionStatus.CREDITING_ITEM, AuctionStatus.RELEASING_LOSERS,
                AuctionStatus.CLOSED, AuctionStatus.FAILED_SETTLEMENT);

        verify(memberships).requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.READ, ROLES);
        verify(market).requireEnabled(COURSE_ID, USER_ID);
    }

    @Test
    void listHistory_should_queryUpdatedDesc_whenRequested() {
        AuctionEntity entity = sampleAuction(AuctionStatus.CANCELLED);
        Page<AuctionEntity> page = new PageImpl<>(List.of(entity), PageRequest.of(0, 10), 1);
        when(auctions.pageHistoryByUpdate(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 10)))).thenReturn(page);

        PageResponseDto<AuctionResponseDto> result = service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 10, "updated_desc", null);

        assertThat(result.content()).hasSize(1);
        verify(auctions).pageHistoryByUpdate(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 10)));
    }

    @Test
    void listHistory_should_queryCreatedDesc_whenRequested() {
        AuctionEntity entity = sampleAuction(AuctionStatus.MARKED_DESERTED);
        Page<AuctionEntity> page = new PageImpl<>(List.of(entity), PageRequest.of(1, 5), 1);
        when(auctions.pageHistoryByCreation(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(1, 5)))).thenReturn(page);

        PageResponseDto<AuctionResponseDto> result = service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 1, 5, "created_desc", null);

        assertThat(result.content()).hasSize(1);
        verify(auctions).pageHistoryByCreation(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(1, 5)));
    }

    @Test
    void listHistory_should_filterBySingleHistoryStatus_whenValidStatusPassed() {
        AuctionEntity entity = sampleAuction(AuctionStatus.CANCELLED);
        Page<AuctionEntity> page = new PageImpl<>(List.of(entity), PageRequest.of(0, 20), 1);
        when(auctions.pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 20)))).thenReturn(page);

        service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 20, "finished_desc", "CANCELLED");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<AuctionStatus>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(auctions).pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), captor.capture(), eq(PageRequest.of(0, 20)));
        assertThat(captor.getValue()).containsExactly(AuctionStatus.CANCELLED);
    }

    @Test
    void listHistory_should_acceptEndedDescAlias() {
        Page<AuctionEntity> page = new PageImpl<>(List.of(), PageRequest.of(0, 20), 0);
        when(auctions.pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 20)))).thenReturn(page);

        service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 20, "ended_desc", null);
        verify(auctions).pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 20)));
    }

    @Test
    void listHistory_should_clampSizeToMax() {
        Page<AuctionEntity> page = new PageImpl<>(List.of(), PageRequest.of(0, 100), 0);
        when(auctions.pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 100)))).thenReturn(page);

        service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 500, null, null);
        verify(auctions).pageHistoryByFinished(eq(ORG_A), eq(COURSE_ID), any(), eq(PageRequest.of(0, 100)));
    }

    @Test
    void listHistory_should_rejectNegativePage() {
        assertThatThrownBy(() -> service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, -1, 20, null, null))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(ex -> {
                    InvalidRequestException ire = (InvalidRequestException) ex;
                    assertThat(ire.getField()).isEqualTo("page");
                    assertThat(ire.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -10})
    void listHistory_should_rejectNonPositiveSize(int size) {
        assertThatThrownBy(() -> service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, size, null, null))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(ex -> {
                    InvalidRequestException ire = (InvalidRequestException) ex;
                    assertThat(ire.getField()).isEqualTo("size");
                    assertThat(ire.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"schedule", "SCHEDULE", "newest", "invalid", ""})
    void listHistory_should_rejectUnknownSort(String sort) {
        assertThatThrownBy(() -> service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 20, sort, null))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(ex -> {
                    InvalidRequestException ire = (InvalidRequestException) ex;
                    assertThat(ire.getField()).isEqualTo("sort");
                    assertThat(ire.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "SCHEDULED", "OPEN", "draft", "open", "UNKNOWN"})
    void listHistory_should_rejectNonHistoryStatus(String status) {
        assertThatThrownBy(() -> service.listHistory(ORG_A, COURSE_ID, USER_ID, ROLES, 0, 20, null, status))
                .isInstanceOf(InvalidRequestException.class)
                .satisfies(ex -> {
                    InvalidRequestException ire = (InvalidRequestException) ex;
                    assertThat(ire.getField()).isEqualTo("status");
                    assertThat(ire.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                });
    }

    @Test
    void detail_should_returnAuction_whenFound() {
        UUID id = UUID.randomUUID();
        AuctionEntity entity = sampleAuction(AuctionStatus.OPEN);
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, id, COURSE_ID)).thenReturn(Optional.of(entity));

        AuctionResponseDto dto = service.detail(ORG_A, COURSE_ID, id, USER_ID, ROLES);
        assertThat(dto.getId()).isEqualTo(entity.getId());
        assertThat(dto.getCourseId()).isEqualTo(COURSE_ID);
    }

    @Test
    void detail_should_throwNotFound_whenMissing() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, id, COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.detail(ORG_A, COURSE_ID, id, USER_ID, ROLES))
                .isInstanceOf(AuctionNotFoundException.class);
    }

    @Test
    void bids_should_mapEachRevision_withRosterNameAndState() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, id, COURSE_ID))
                .thenReturn(Optional.of(sampleAuction(AuctionStatus.OPEN)));
        LocalDateTime at = LocalDateTime.of(2026, 10, 30, 14, 5, 12);
        List<AuctionBidHistoryView> rows = List.of(
                view(9L, "u-1", "150.00", at, 2L, 2L, AuctionBidStatus.OUTBID, null),
                view(8L, "u-2", "140.00", at.minusMinutes(1), 1L, 1L, AuctionBidStatus.WINNING, null),
                view(7L, "u-3", "130.00", at.minusMinutes(2), 1L, 1L, AuctionBidStatus.RELEASED, at),
                view(6L, "u-1", "100.00", at.minusMinutes(3), 1L, 2L, AuctionBidStatus.OUTBID, null));
        when(revisions.pageAuctionHistory(ORG_A, id, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(rows, PageRequest.of(0, 20), 4));
        when(names.of(ORG_A, COURSE_ID)).thenReturn(java.util.Map.of("u-1", "Ana Pérez"));

        PageResponseDto<AuctionBidHistoryItemDto> page = service.bids(ORG_A, COURSE_ID, id, USER_ID, ROLES, 0, 20);

        assertThat(page.content()).extracting(AuctionBidHistoryItemDto::status).containsExactly(
                AuctionBidHistoryStatus.ACTIVE, AuctionBidHistoryStatus.WINNING,
                AuctionBidHistoryStatus.WITHDRAWN, AuctionBidHistoryStatus.REPLACED);
        AuctionBidHistoryItemDto first = page.content().getFirst();
        assertThat(first.bidId()).isEqualTo(9L);
        assertThat(first.displayName()).isEqualTo("Ana Pérez");
        assertThat(first.amount()).isEqualByComparingTo("150.00");
        assertThat(first.placedAt()).isEqualTo(at);
        assertThat(page.content().get(1).displayName()).isNull();
        assertThat(page.page().totalElements()).isEqualTo(4);
        verify(market).requireEnabled(COURSE_ID, USER_ID);
    }

    @Test
    void bids_should_throwNotFound_forAnAuctionOutsideTheCourse() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, id, COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.bids(ORG_A, COURSE_ID, id, USER_ID, ROLES, 0, 20))
                .isInstanceOf(AuctionNotFoundException.class);
        org.mockito.Mockito.verifyNoInteractions(revisions, names);
    }

    @Test
    void bids_should_clampSize_andRejectANegativePage() {
        UUID id = UUID.randomUUID();
        when(auctions.findByOrganizationIdAndIdAndCourseId(ORG_A, id, COURSE_ID))
                .thenReturn(Optional.of(sampleAuction(AuctionStatus.CLOSED)));
        when(revisions.pageAuctionHistory(ORG_A, id, PageRequest.of(0, 100))).thenReturn(Page.empty());

        assertThat(service.bids(ORG_A, COURSE_ID, id, USER_ID, ROLES, 0, 500).content()).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(names);
        assertThatThrownBy(() -> service.bids(ORG_A, COURSE_ID, id, USER_ID, ROLES, -1, 20))
                .isInstanceOf(InvalidRequestException.class);
    }

    private static AuctionBidHistoryView view(Long id, String student, String amount, LocalDateTime at,
            Long sequence, Long latest, AuctionBidStatus status, LocalDateTime withdrawnAt) {
        AuctionBidHistoryView view = org.mockito.Mockito.mock(AuctionBidHistoryView.class,
                org.mockito.Mockito.withSettings().strictness(org.mockito.quality.Strictness.LENIENT));
        when(view.getRevisionId()).thenReturn(id);
        when(view.getStudentId()).thenReturn(student);
        when(view.getAmount()).thenReturn(new BigDecimal(amount));
        when(view.getPlacedAt()).thenReturn(at);
        when(view.getRevisionSequence()).thenReturn(sequence);
        when(view.getLatestSequence()).thenReturn(latest);
        when(view.getBidStatus()).thenReturn(status);
        when(view.getWithdrawnAt()).thenReturn(withdrawnAt);
        return view;
    }

    private static AuctionEntity sampleAuction(AuctionStatus status) {
        AuctionEntity entity = new AuctionEntity();
        entity.setCourseId(COURSE_ID);
        entity.setCreatedBy("prof-1");
        entity.setMode(AuctionMode.VISIBLE);
        entity.setStatus(status);
        entity.setBaseAmount(BigDecimal.TEN);
        entity.setMinIncrement(BigDecimal.ONE);
        entity.setDurationMinutes(120);
        entity.setItemSnapshot(AuctionItemSnapshot.builder()
                .templateId("t1")
                .itemType(ItemType.SHIELD)
                .itemName("Shield")
                .charges(1)
                .build());
        return entity;
    }
}
