package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionResultState;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BestBidVisibility;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBestBidView;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.DecimalNode;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Unit rules of the single-auction read (US-8397 / Task-12134). */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionQueryService.getById")
class AuctionQueryServiceTest {

    private static final String COURSE_ID = "course-1";
    private static final String STUDENT = "student-1";
    private static final String PROFESSOR = "prof-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final Set<UserRole> STUDENT_ROLES = Set.of(UserRole.STUDENT);
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    /** Fixed instant: 12:00 UTC, with the visible auction ending at 12:03 (final phase of 5 minutes). */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
    private static final BigDecimal LIVE_BEST = new BigDecimal("200.50");
    /** Distinct from {@link #LIVE_BEST}, so a student shown the wrong source fails an assertion. */
    private static final BigDecimal FROZEN_BEST = new BigDecimal("150.25");
    /** Auctions of the page that checks the lookups are grouped, not issued one per auction. */
    private static final int PAGE_SIZE = 5;
    /** Positions of the page in their final blind phase; the others are still visible. */
    private static final Set<Integer> FROZEN_POSITIONS = Set.of(1, 4);

    @Mock private CourseMembershipService memberships;
    @Mock private CourseMarketAvailabilityService market;
    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private AuctionResultReader results;
    @Mock private AuctionFrozenBestBid frozen;

    private AuctionQueryService service;

    @BeforeEach
    void setUp() {
        service = new AuctionQueryService(memberships, market, auctions, bids, results, frozen, CLOCK);
    }

    @Nested
    @DisplayName("as an enrolled student")
    class AsStudent {

        @Test
        @DisplayName("an open visible auction in its final phase carries the phase, an empty frozen best and the result")
        void openVisible_should_carryTheListingFacts() {
            AuctionEntity open = stored(auction(AuctionStatus.OPEN, AuctionMode.VISIBLE));
            AuctionResultDto result = AuctionResultDto.builder().state(AuctionResultState.OPEN).build();
            when(results.read(open, true, STUDENT)).thenReturn(result);

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);

            assertThat(detail.getStatus()).isEqualTo(AuctionStatus.OPEN);
            assertThat(detail.getBestBid()).isEqualTo(NullNode.getInstance());
            assertThat(detail.getInFinalPhase()).isTrue();
            assertThat(detail.getResult()).isSameAs(result);
            verify(memberships).requireStudent(COURSE_ID, STUDENT);
            verify(market).requireEnabled(COURSE_ID, STUDENT);
        }

        @Test
        @DisplayName("an open blind auction never exposes a best offer nor a final phase")
        void openBlind_should_hideTheBestBid() {
            stored(auction(AuctionStatus.OPEN, AuctionMode.BLIND));

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);

            assertThat(detail.getBestBid()).isNull();
            assertThat(detail.getInFinalPhase()).isNull();
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"CANCELLED", "MARKED_DESERTED"})
        @DisplayName("an auction that is no longer open has no best offer, no final phase and the result of the reader")
        void ended_should_carryOnlyTheStoredFacts(AuctionStatus state) {
            AuctionEntity ended = stored(auction(state, AuctionMode.VISIBLE));
            AuctionResultDto result = AuctionResultDto.builder().state(AuctionResultState.CANCELLED).build();
            when(results.read(ended, true, STUDENT)).thenReturn(result);

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);

            assertThat(detail.getStatus()).isEqualTo(state);
            assertThat(detail.getBestBid()).isNull();
            assertThat(detail.getInFinalPhase()).isNull();
            assertThat(detail.getResult()).isSameAs(result);
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED"})
        @DisplayName("an auction in preparation is not found, so its existence does not leak")
        void preparation_should_beNotFound(AuctionStatus state) {
            stored(auction(state, AuctionMode.VISIBLE));

            assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                    .isInstanceOf(AuctionNotFoundException.class);
        }

        @Test
        @DisplayName("an auction cancelled before it ever opened is not found")
        void cancelledBeforeOpening_should_beNotFound() {
            stored(neverOpened(AuctionStatus.CANCELLED));

            assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                    .isInstanceOf(AuctionNotFoundException.class);
        }

        @Test
        @DisplayName("a student not enrolled is rejected before the market or the auction are read")
        void notEnrolled_should_stopBeforeAnyRead() {
            doThrow(new StudentNotEnrolledException(STUDENT, COURSE_ID))
                    .when(memberships).requireStudent(COURSE_ID, STUDENT);

            assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                    .isInstanceOf(StudentNotEnrolledException.class);
            verifyNoInteractions(market, auctions);
        }
    }

    @Nested
    @DisplayName("as course staff")
    class AsStaff {

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"DRAFT", "SCHEDULED", "CANCELLED"})
        @DisplayName("a professor with read access reads the auction in any state")
        void professor_should_readAnyState(AuctionStatus state) {
            AuctionEntity read = stored(auction(state, AuctionMode.VISIBLE));
            AuctionResultDto result = AuctionResultDto.builder().state(AuctionResultState.CANCELLED).build();
            when(results.read(read, false, PROFESSOR)).thenReturn(result);

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, PROFESSOR, PROFESSOR_ROLES);

            assertThat(detail.getStatus()).isEqualTo(state);
            assertThat(detail.getResult()).isSameAs(result);
            assertThat(detail.getBestBid()).isNull();
            verify(memberships).requireAuctionStaff(COURSE_ID, PROFESSOR, CourseAccessLevel.READ, PROFESSOR_ROLES);
        }

        @Test
        @DisplayName("a professor still reads an auction cancelled before it ever opened")
        void professor_should_readACancelledDraft() {
            stored(neverOpened(AuctionStatus.CANCELLED));

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, PROFESSOR, PROFESSOR_ROLES);

            assertThat(detail.getStatus()).isEqualTo(AuctionStatus.CANCELLED);
        }

        @Test
        @DisplayName("ADMIN skips the assignment but not the market gate")
        void admin_should_skipTheAssignment() {
            stored(auction(AuctionStatus.OPEN, AuctionMode.BLIND));

            service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, "admin-1", Set.of(UserRole.ADMIN));

            verifyNoInteractions(memberships);
            verify(market).requireEnabled(COURSE_ID, "admin-1");
        }

        @Test
        @DisplayName("a caller with no accepted role is denied before any read")
        void noRole_should_beDenied() {
            assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, "x", Set.of()))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(memberships, market, auctions, bids, frozen);
        }
    }

    @Nested
    @DisplayName("best_bid projection")
    class BestBidProjection {

        private static final String MATRIX = "ar.edu.utn.frc.tup.p4.services.impl.AuctionQueryServiceTest#matrix";
        private static final UUID SECOND_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000002");
        private static final UUID THIRD_ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000003");

        @ParameterizedTest(name = "detail: {0} as {1}")
        @MethodSource(MATRIX)
        @DisplayName("the detail shows the live or the frozen best only where the matrix says so")
        void getById_should_projectTheMatrix(Cell cell, Viewer viewer) {
            stored(cell.auction(AUCTION_ID));
            stubSource(AUCTION_ID, viewer.expects(cell));

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, viewer.userId, viewer.roles);

            assertValue(detail.getBestBid(), viewer.expects(cell));
            assertLookups(viewer.expects(cell));
        }

        @ParameterizedTest(name = "detail without bids: {0} as {1}")
        @MethodSource(MATRIX)
        @DisplayName("a shown cell without a best bid is an empty node, a hidden one stays absent")
        void getById_should_projectNullNode_when_noBidCounts(Cell cell, Viewer viewer) {
            stored(cell.auction(AUCTION_ID));

            AuctionDetailDto detail = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, viewer.userId, viewer.roles);

            assertThat(detail.getBestBid()).isEqualTo(
                    viewer.expects(cell) != BestBidVisibility.HIDDEN ? NullNode.getInstance() : null);
        }

        @ParameterizedTest(name = "listing: {0} as {1}")
        @MethodSource(MATRIX)
        @DisplayName("the listing shows the live or the frozen best only where the matrix says so")
        void listOpen_should_projectTheMatrix(Cell cell, Viewer viewer) {
            page(cell.auction(AUCTION_ID));
            stubSource(AUCTION_ID, viewer.expects(cell));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, viewer.userId, viewer.roles);

            assertThat(items).hasSize(1);
            assertValue(items.get(0).getBestBid(), viewer.expects(cell));
            assertLookups(viewer.expects(cell));
        }

        @ParameterizedTest(name = "listing without bids: {0} as {1}")
        @MethodSource(MATRIX)
        @DisplayName("a listed shown cell without a best bid is an empty node, a hidden one stays absent")
        void listOpen_should_projectNullNode_when_noBidCounts(Cell cell, Viewer viewer) {
            page(cell.auction(AUCTION_ID));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, viewer.userId, viewer.roles);

            assertThat(items.get(0).getBestBid()).isEqualTo(
                    viewer.expects(cell) != BestBidVisibility.HIDDEN ? NullNode.getInstance() : null);
        }

        @Test
        @DisplayName("the live amount is a decimal node that keeps the stored value without rounding")
        void liveAmount_should_keepTheStoredValue() {
            stored(Cell.VISIBLE_BEFORE_FINAL.auction(AUCTION_ID));
            counted(AUCTION_ID, LIVE_BEST);

            JsonNode best = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES).getBestBid();

            assertThat(best).isInstanceOf(DecimalNode.class);
            assertThat(best.isNumber()).isTrue();
            assertThat(best.decimalValue()).isEqualTo(new BigDecimal("200.50"));
        }

        @Test
        @DisplayName("the detail reads the best with the id of the stored auction, the one it queried")
        void getById_should_readTheBestWithTheStoredAuctionId() {
            stored(Cell.VISIBLE_BEFORE_FINAL.auction(SECOND_ID));
            counted(SECOND_ID, LIVE_BEST);

            JsonNode best = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES).getBestBid();

            assertThat(best.decimalValue()).isEqualTo(LIVE_BEST);
        }

        @Test
        @DisplayName("a staff page of three auctions reads the best amounts in one query for all the ids")
        void staffPage_should_runOneQuery() {
            page(Cell.VISIBLE_BEFORE_FINAL.auction(AUCTION_ID), Cell.VISIBLE_IN_FINAL.auction(SECOND_ID),
                    Cell.BLIND_MODE.auction(THIRD_ID));
            when(bids.findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID, SECOND_ID, THIRD_ID), AuctionBidStatus.confirmed()))
                    .thenReturn(List.of(new Row(AUCTION_ID, LIVE_BEST), new Row(THIRD_ID, new BigDecimal("300.00"))));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR, PROFESSOR_ROLES);

            assertThat(items).extracting(item -> item.getBestBid().isNull()).containsExactly(false, true, false);
            verify(bids, times(1)).findBestAmounts(eq(TestOrganizations.ORG_A), any(), any());
            verify(bids).findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID, SECOND_ID, THIRD_ID), AuctionBidStatus.confirmed());
            verifyNoInteractions(frozen);
        }

        @Test
        @DisplayName("a student page of sealed auctions only never reads the live bids, only the frozen best")
        void studentSealedPage_should_notReadAnyLiveBid() {
            page(Cell.VISIBLE_IN_FINAL.auction(AUCTION_ID), Cell.BLIND_MODE.auction(SECOND_ID),
                    Cell.FAIL_CLOSED.auction(THIRD_ID));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES);

            assertThat(items).extracting(AuctionListItemDto::getBestBid)
                    .containsExactly(NullNode.getInstance(), null, null);
            verifyNoInteractions(bids);
            verify(frozen).of(withId(AUCTION_ID));
            verifyNoMoreInteractions(frozen);
        }

        @Test
        @DisplayName("a mixed page: the student sees the live, the frozen and no best; the professor sees all live")
        void mixedPage_should_revealPerRole() {
            page(Cell.VISIBLE_BEFORE_FINAL.auction(AUCTION_ID), Cell.VISIBLE_IN_FINAL.auction(SECOND_ID),
                    Cell.BLIND_MODE.auction(THIRD_ID));
            when(bids.findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID), AuctionBidStatus.confirmed()))
                    .thenReturn(List.of(new Row(AUCTION_ID, LIVE_BEST)));
            when(bids.findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID, SECOND_ID, THIRD_ID), AuctionBidStatus.confirmed()))
                    .thenReturn(List.of(new Row(AUCTION_ID, LIVE_BEST), new Row(SECOND_ID, new BigDecimal("250.00")),
                            new Row(THIRD_ID, new BigDecimal("300.00"))));
            when(frozen.of(withId(SECOND_ID))).thenReturn(Optional.of(FROZEN_BEST));

            List<AuctionListItemDto> asStudent = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES);
            List<AuctionListItemDto> asProfessor = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, PROFESSOR, PROFESSOR_ROLES);

            assertThat(asStudent).extracting(item -> item.getBestBid() == null ? null : item.getBestBid().decimalValue())
                    .containsExactly(LIVE_BEST, FROZEN_BEST, null);
            assertThat(asProfessor).extracting(item -> item.getBestBid().decimalValue())
                    .containsExactly(LIVE_BEST, new BigDecimal("250.00"), new BigDecimal("300.00"));
            verify(bids).findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID), AuctionBidStatus.confirmed());
            verify(bids).findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID, SECOND_ID, THIRD_ID), AuctionBidStatus.confirmed());
            verifyNoMoreInteractions(bids);
            verify(frozen).of(withId(SECOND_ID));
            verifyNoMoreInteractions(frozen);
        }

        @ParameterizedTest
        @EnumSource(value = Viewer.class)
        @DisplayName("an empty listing reads no bid for any role")
        void emptyListing_should_notReadAnyBid(Viewer viewer) {
            page();

            assertThat(service.listOpen(TestOrganizations.ORG_A, COURSE_ID, viewer.userId, viewer.roles)).isEmpty();
            verifyNoInteractions(bids, frozen);
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"CANCELLED", "MARKED_DESERTED"})
        @DisplayName("the detail of a non-open auction reads no bid, for staff or students")
        void nonOpenDetail_should_notReadAnyBid(AuctionStatus state) {
            stored(auction(state, AuctionMode.VISIBLE));

            AuctionDetailDto asStaff = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, PROFESSOR, PROFESSOR_ROLES);
            AuctionDetailDto asStudent = service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);

            assertThat(asStaff.getBestBid()).isNull();
            assertThat(asStudent.getBestBid()).isNull();
            verifyNoInteractions(bids, frozen);
        }

        @Test
        @DisplayName("a caller who is a student and a professor projects as a student")
        void studentAndProfessor_should_projectAsStudent() {
            Set<UserRole> roles = Set.of(UserRole.STUDENT, UserRole.PROFESSOR);
            stored(Cell.VISIBLE_IN_FINAL.auction(AUCTION_ID));
            page(Cell.VISIBLE_IN_FINAL.auction(AUCTION_ID));
            when(frozen.of(withId(AUCTION_ID))).thenReturn(Optional.of(FROZEN_BEST));

            assertThat(service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, roles).getBestBid().decimalValue())
                    .isEqualTo(FROZEN_BEST);
            assertThat(service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, roles).get(0).getBestBid().decimalValue())
                    .isEqualTo(FROZEN_BEST);
            verify(memberships, times(2)).requireStudent(COURSE_ID, STUDENT);
            verifyNoInteractions(bids);
        }

        @Test
        @DisplayName("a caller who is an admin and a student projects as staff")
        void adminAndStudent_should_projectAsStaff() {
            Set<UserRole> roles = Set.of(UserRole.ADMIN, UserRole.STUDENT);
            stored(Cell.BLIND_MODE.auction(AUCTION_ID));
            page(Cell.BLIND_MODE.auction(AUCTION_ID));
            counted(AUCTION_ID, LIVE_BEST);

            assertThat(service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, "admin-1", roles).getBestBid().decimalValue())
                    .isEqualTo(LIVE_BEST);
            assertThat(service.listOpen(TestOrganizations.ORG_A, COURSE_ID, "admin-1", roles).get(0).getBestBid().decimalValue())
                    .isEqualTo(LIVE_BEST);
            verifyNoInteractions(memberships);
            verifyNoInteractions(frozen);
        }

        @Test
        @DisplayName("a student who fails authorization gets no projection and no bid or frozen read")
        void unauthorized_should_notReadAnyBid() {
            doThrow(new StudentNotEnrolledException(STUDENT, COURSE_ID))
                    .when(memberships).requireStudent(COURSE_ID, STUDENT);

            assertThatThrownBy(() -> service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES))
                    .isInstanceOf(StudentNotEnrolledException.class);
            verifyNoInteractions(bids, frozen, auctions);
        }

        private void counted(UUID auctionId, BigDecimal best) {
            when(bids.findBestAmounts(TestOrganizations.ORG_A, List.of(auctionId), AuctionBidStatus.confirmed()))
                    .thenReturn(List.of(new Row(auctionId, best)));
        }

        private void stubSource(UUID auctionId, BestBidVisibility expected) {
            switch (expected) {
                case LIVE -> counted(auctionId, LIVE_BEST);
                case FROZEN -> when(frozen.of(withId(auctionId))).thenReturn(Optional.of(FROZEN_BEST));
                case HIDDEN -> { }
            }
        }

        private void assertValue(JsonNode best, BestBidVisibility expected) {
            if (expected == BestBidVisibility.HIDDEN) {
                assertThat(best).isNull();
                return;
            }
            assertThat(best).isInstanceOf(DecimalNode.class);
            assertThat(best.decimalValue())
                    .isEqualTo(expected == BestBidVisibility.LIVE ? LIVE_BEST : FROZEN_BEST);
        }

        private void assertLookups(BestBidVisibility expected) {
            switch (expected) {
                case LIVE -> {
                    verify(bids, times(1)).findBestAmounts(TestOrganizations.ORG_A, List.of(AUCTION_ID), AuctionBidStatus.confirmed());
                    verifyNoMoreInteractions(bids);
                    verifyNoInteractions(frozen);
                }
                case FROZEN -> {
                    verify(frozen, times(1)).of(withId(AUCTION_ID));
                    verifyNoMoreInteractions(frozen);
                    verifyNoInteractions(bids);
                }
                case HIDDEN -> verifyNoInteractions(bids, frozen);
            }
        }
    }

    /**
     * Frozen best bid of the final blind phase (US-8396 T01 / Task-8415 S2b): how many lookups a page issues.
     * Kept in its own group, next to the S2a projection group.
     */
    @Nested
    @DisplayName("frozen best_bid projection")
    class FrozenBestProjection {

        @Test
        @DisplayName("a student page of blind auctions only reads neither the bids nor the frozen best")
        void studentBlindPage_should_readNothing() {
            page(Cell.BLIND_MODE.auction(AUCTION_ID), Cell.FAIL_CLOSED.auction(UUID.randomUUID()));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES);

            assertThat(items).extracting(AuctionListItemDto::getBestBid).containsOnlyNulls();
            verifyNoInteractions(bids, frozen);
        }

        @Test
        @DisplayName("a student page of two frozen auctions issues two frozen lookups and no live lookup")
        void studentFrozenPage_should_readOneFrozenBestPerAuction() {
            UUID second = UUID.randomUUID();
            page(Cell.VISIBLE_IN_FINAL.auction(AUCTION_ID), Cell.PAST_END.auction(second));
            when(frozen.of(withId(AUCTION_ID))).thenReturn(Optional.of(FROZEN_BEST));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES);

            assertThat(items).extracting(item -> item.getBestBid().isNull() ? null : item.getBestBid().decimalValue())
                    .containsExactly(FROZEN_BEST, null);
            verifyNoInteractions(bids);
            verify(frozen).of(withId(AUCTION_ID));
            verify(frozen).of(withId(second));
            verifyNoMoreInteractions(frozen);
        }

        @Test
        @DisplayName("a mixed student page: one grouped live lookup over the live ids, one frozen lookup per frozen auction")
        void studentMixedPage_should_groupTheLiveLookupAndReadEachFrozenBest() {
            List<AuctionEntity> open = new ArrayList<>();
            List<UUID> liveIds = new ArrayList<>();
            List<UUID> frozenIds = new ArrayList<>();
            for (int index = 0; index < PAGE_SIZE; index++) {
                UUID id = new UUID(0L, index + 1L);
                boolean inFinalPhase = FROZEN_POSITIONS.contains(index);
                open.add((inFinalPhase ? Cell.VISIBLE_IN_FINAL : Cell.VISIBLE_BEFORE_FINAL).auction(id));
                (inFinalPhase ? frozenIds : liveIds).add(id);
            }
            page(open.toArray(AuctionEntity[]::new));
            when(bids.findBestAmounts(TestOrganizations.ORG_A, liveIds, AuctionBidStatus.confirmed())).thenReturn(List.of());
            frozenIds.forEach(id -> when(frozen.of(withId(id))).thenReturn(Optional.of(FROZEN_BEST)));

            List<AuctionListItemDto> items = service.listOpen(TestOrganizations.ORG_A, COURSE_ID, STUDENT, STUDENT_ROLES);

            assertThat(items).hasSize(PAGE_SIZE);
            FROZEN_POSITIONS.forEach(position ->
                    assertThat(items.get(position).getBestBid().decimalValue()).isEqualTo(FROZEN_BEST));
            assertThat(items.get(0).getBestBid()).isEqualTo(NullNode.getInstance());
            verify(bids, times(1)).findBestAmounts(eq(TestOrganizations.ORG_A), any(), any());
            verify(bids).findBestAmounts(TestOrganizations.ORG_A, liveIds, AuctionBidStatus.confirmed());
            verify(frozen, times(FROZEN_POSITIONS.size())).of(any());
            frozenIds.forEach(id -> verify(frozen).of(withId(id)));
        }
    }

    private void page(AuctionEntity... open) {
        when(auctions.findOpenByCourseId(TestOrganizations.ORG_A, COURSE_ID, LocalDateTime.of(2026, 10, 19, 12, 0)))
                .thenReturn(List.of(open));
    }

    @Test
    @DisplayName("a disabled market rejects the read before the auction is loaded")
    void disabledMarket_should_stopBeforeTheRead() {
        doThrow(new CourseMarketDisabledException(COURSE_ID)).when(market).requireEnabled(any(), any());

        assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                .isInstanceOf(CourseMarketDisabledException.class);
        verifyNoInteractions(auctions);
    }

    @Test
    @DisplayName("an auction absent from the course is not found")
    void absent_should_beNotFound() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                .isInstanceOf(AuctionNotFoundException.class);
    }

    @Test
    @DisplayName("an auction of another organization is looked up with the caller organization and is not found")
    void otherOrganization_should_beNotFound_likeAnAbsentAuction() {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_B, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(TestOrganizations.ORG_B, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES))
                .isInstanceOf(AuctionNotFoundException.class)
                .hasMessage("La subasta no existe en el curso " + COURSE_ID);
        verify(auctions).findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_B, AUCTION_ID, COURSE_ID);
        verifyNoMoreInteractions(auctions);
    }

    @Test
    @DisplayName("reading only looks the auction up and never writes")
    void read_should_onlyLookTheAuctionUp() {
        stored(auction(AuctionStatus.OPEN, AuctionMode.VISIBLE));

        service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);
        service.getById(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, STUDENT, STUDENT_ROLES);

        verify(auctions, org.mockito.Mockito.times(2)).findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID,
                COURSE_ID);
        verifyNoMoreInteractions(auctions);
    }

    /**
     * Every role x phase combination of the best-bid matrix.
     *
     * @return pairs of (auction cell, viewer)
     */
    static Stream<Arguments> matrix() {
        return Arrays.stream(Cell.values())
                .flatMap(cell -> Arrays.stream(Viewer.values()).map(viewer -> Arguments.of(cell, viewer)));
    }

    /** Open auctions judged by the fixed clock (12:00) into each phase, with the ways to reach it. */
    private enum Cell {
        VISIBLE_BEFORE_FINAL(AuctionMode.VISIBLE, "2026-10-19T12:30:00", 5),
        VISIBLE_IN_FINAL(AuctionMode.VISIBLE, "2026-10-19T12:03:00", 5),
        BLIND_MODE(AuctionMode.BLIND, "2026-10-19T12:30:00", null),
        FAIL_CLOSED(AuctionMode.VISIBLE, "2026-10-19T12:30:00", null),
        PAST_END(AuctionMode.VISIBLE, "2026-10-19T11:59:00", 5);

        private final AuctionMode mode;
        private final LocalDateTime endsAt;
        private final Integer finalPhaseMinutes;

        Cell(AuctionMode mode, String endsAt, Integer finalPhaseMinutes) {
            this.mode = mode;
            this.endsAt = LocalDateTime.parse(endsAt);
            this.finalPhaseMinutes = finalPhaseMinutes;
        }

        AuctionEntity auction(UUID id) {
            AuctionEntity auction = AuctionQueryServiceTest.auction(AuctionStatus.OPEN, mode);
            auction.setEndsAt(endsAt);
            auction.setFinalPhaseMinutes(finalPhaseMinutes);
            ReflectionTestUtils.setField(auction, "id", id);
            return auction;
        }
    }

    /**
     * Callers of the matrix: staff read the live best in every phase, a student reads the live best before the
     * final phase, the frozen best inside it and nothing in a blind auction.
     */
    private enum Viewer {
        STUDENT("student-1", Set.of(UserRole.STUDENT), false),
        PROFESSOR("prof-1", Set.of(UserRole.PROFESSOR), true),
        GESTOR("gestor-1", Set.of(UserRole.GESTOR), true),
        ADMIN("admin-1", Set.of(UserRole.ADMIN), true);

        private final String userId;
        private final Set<UserRole> roles;
        private final boolean staff;

        Viewer(String userId, Set<UserRole> roles, boolean staff) {
            this.userId = userId;
            this.roles = roles;
            this.staff = staff;
        }

        BestBidVisibility expects(Cell cell) {
            if (staff) {
                return BestBidVisibility.LIVE;
            }
            return switch (cell) {
                case VISIBLE_BEFORE_FINAL -> BestBidVisibility.LIVE;
                case VISIBLE_IN_FINAL, PAST_END -> BestBidVisibility.FROZEN;
                case BLIND_MODE, FAIL_CLOSED -> BestBidVisibility.HIDDEN;
            };
        }
    }

    /**
     * Grouped best-amount row as the repository projection returns it.
     *
     * @param auctionId auction the amount belongs to
     * @param amount    highest counted amount
     */
    private record Row(UUID auctionId, BigDecimal amount) implements AuctionBestBidView {
        @Override
        public UUID getAuctionId() {
            return auctionId;
        }

        @Override
        public BigDecimal getAmount() {
            return amount;
        }
    }

    /**
     * Matches the auction the frozen best is asked for by its identifier.
     *
     * @param id identifier of the expected auction
     * @return a Mockito matcher placeholder
     */
    private static AuctionEntity withId(UUID id) {
        return argThat(auction -> auction != null && id.equals(auction.getId()));
    }

    /**
     * Makes the repository return the auction for the course.
     *
     * @param auction stored aggregate
     * @return the same aggregate
     */
    private AuctionEntity stored(AuctionEntity auction) {
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));
        return auction;
    }

    /**
     * Builds an auction of the course that never opened: no opening time and
     * no frozen snapshot, as a draft or scheduled auction leaves them.
     *
     * @param status lifecycle state
     * @return the aggregate
     */
    private static AuctionEntity neverOpened(AuctionStatus status) {
        AuctionEntity auction = auction(status, AuctionMode.VISIBLE);
        auction.setStartsAt(null);
        auction.setEndsAt(null);
        ReflectionTestUtils.setField(auction, "snapshotFrozen", false);
        return auction;
    }

    /**
     * Builds an auction of the course in the given state and mode; any state
     * past preparation carries the opening marker the opening path persists.
     *
     * @param status lifecycle state
     * @param mode   bidding mode
     * @return the aggregate
     */
    private static AuctionEntity auction(AuctionStatus status, AuctionMode mode) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(PROFESSOR);
        auction.setStatus(status);
        auction.setMode(mode);
        auction.setStartsAt(LocalDateTime.parse("2026-10-19T11:00:00"));
        auction.setEndsAt(LocalDateTime.parse("2026-10-19T12:03:00"));
        auction.setFinalPhaseMinutes(mode == AuctionMode.VISIBLE ? 5 : null);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        ReflectionTestUtils.setField(auction, "snapshotFrozen", !status.isBeforeOpening());
        return auction;
    }
}
