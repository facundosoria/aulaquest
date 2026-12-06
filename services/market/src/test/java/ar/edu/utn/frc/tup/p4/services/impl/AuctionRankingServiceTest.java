package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionRankingDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRankingRow;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Unit rules of the auction ranking read: ordering, privacy per mode and phase, names. */
@ExtendWith(MockitoExtension.class)
@DisplayName("AuctionRankingService.ranking")
class AuctionRankingServiceTest {

    private static final String COURSE_ID = "course-1";
    private static final String ME = "student-me";
    private static final String PROFESSOR = "prof-1";
    private static final UUID AUCTION_ID = UUID.fromString("b79e6bd3-4217-4a6c-bae9-739ce8db1831");
    private static final Set<UserRole> STUDENT_ROLES = Set.of(UserRole.STUDENT);
    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);
    /** Fixed instant: 12:00 UTC. A visible auction ending at 14:00 is still in its visible phase. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-19T12:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime VISIBLE_END = LocalDateTime.parse("2026-10-19T14:00:00");
    /** Ends at 12:03 with a final phase of five minutes: at 12:00 it is in its final blind phase. */
    private static final LocalDateTime FINAL_PHASE_END = LocalDateTime.parse("2026-10-19T12:03:00");
    private static final Map<String, String> ROSTER = Map.of(
            "student-me", "Ana Pérez", "s-valentina", "Valentina Cabrera", "s-bruno", "Bruno  de la Torre",
            "s-carla", "Carla", "s-prof", "Docente Uno");

    @Mock private CourseMembershipService memberships;
    @Mock private CourseMarketAvailabilityService market;
    @Mock private AuctionRepository auctions;
    @Mock private AuctionBidRepository bids;
    @Mock private CohortStudentNames names;

    private AuctionRankingService service;

    @BeforeEach
    void setUp() {
        AuctionQueryService access = new AuctionQueryService(memberships, market, auctions, bids, null, null, CLOCK);
        service = new AuctionRankingService(access, market, auctions, bids, names, CLOCK);
    }

    @Nested
    @DisplayName("a student in a visible auction outside its final phase")
    class VisibleStudent {

        @Test
        @DisplayName("ranks one row per student by amount, then arrival, with a position, names and is_me")
        void ranking_should_orderByAmountThenArrival() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row("s-carla", "90", "2026-10-19T11:00:00"), row(ME, "120", "2026-10-19T11:30:00"),
                    row("s-valentina", "150", "2026-10-19T11:40:00"), row("s-bruno", "90", "2026-10-19T10:00:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.mode()).isEqualTo(AuctionMode.VISIBLE);
            assertThat(ranking.totalBidders()).isEqualTo(4);
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::displayName)
                    .containsExactly("Valentina C.", "Ana P.", "Bruno T.", "Carla");
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::position)
                    .containsExactly(1, 2, 3, 3);
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::me)
                    .containsExactly(false, true, false, false);
            assertThat(ranking.myPosition()).isEqualTo(2);
            assertThat(ranking.myAmount()).isEqualByComparingTo("120");
            assertThat(ranking.myPlacedAt()).isEqualTo(LocalDateTime.parse("2026-10-19T11:30:00"));
        }

        @Test
        @DisplayName("equal amounts share a position and keep arrival order inside the tie, as the close draws among them")
        void ranking_should_shareThePositionOfATie() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row("s-carla", "100", "2026-10-19T11:05:00"), row(ME, "100", "2026-10-19T11:00:00"),
                    row("s-bruno", "80", "2026-10-19T10:00:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::position).containsExactly(1, 1, 3);
            assertThat(ranking.entries().getFirst().me()).isTrue();
            assertThat(ranking.myPosition()).isEqualTo(1);
            assertThat(ranking.missingToLead()).as("tied at the top still has to beat it").isEqualTo(1L);
        }

        @Test
        @DisplayName("missing_to_lead is the best amount plus the increment minus the own amount")
        void ranking_should_tellWhatIsMissingToLead() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.missingToLead()).isEqualTo(31L);
        }

        @Test
        @DisplayName("an auction without increment asks for one whole coin over the leader")
        void ranking_should_askForAWholeCoin_withoutIncrement() {
            AuctionEntity auction = auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            auction.setMinIncrement(null);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.missingToLead()).isEqualTo(31L);
        }

        @Test
        @DisplayName("the one alone in the lead has nothing missing")
        void ranking_should_haveNothingMissing_whenLeading() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row(ME, "150", "2026-10-19T11:30:00"), row("s-valentina", "120", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.myPosition()).isEqualTo(1);
            assertThat(ranking.missingToLead()).isNull();
        }

        @Test
        @DisplayName("a caller that did not bid sees the ranking with every own field null")
        void ranking_should_haveNoOwnData_whenTheCallerDidNotBid() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.totalBidders()).isEqualTo(1);
            assertThat(ranking.entries()).hasSize(1).allMatch(entry -> !entry.me());
            assertThat(ranking.myPosition()).isNull();
            assertThat(ranking.myAmount()).isNull();
            assertThat(ranking.myPlacedAt()).isNull();
            assertThat(ranking.missingToLead()).isNull();
        }

        @Test
        @DisplayName("an auction without bids answers an empty ranking")
        void ranking_should_beEmpty_withoutBids() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.totalBidders()).isZero();
            assertThat(ranking.entries()).isEmpty();
            assertThat(ranking.myPosition()).isNull();
            verifyNoInteractions(names);
        }

        @Test
        @DisplayName("a student the roster does not resolve is shown as Estudiante, also when Cursos has no roster")
        void ranking_should_fallBackToAGenericName() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row("s-ghost", "50", "2026-10-19T11:00:00"));
            when(names.of(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(Map.of());

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries().getFirst().displayName()).isEqualTo("Estudiante");
        }

        @Test
        @DisplayName("the answer never carries more than 100 rows, while the total counts every bidder")
        void ranking_should_capTheRows() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            List<AuctionRankingRow> many = IntStream.rangeClosed(1, 130)
                    .mapToObj(i -> row("s-" + i, String.valueOf(i), "2026-10-19T11:00:00")).toList();
            when(bids.findRankingRows(any(), any(), any())).thenReturn(many);
            when(names.of(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(Map.of());

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries()).hasSize(100);
            assertThat(ranking.totalBidders()).isEqualTo(130);
            assertThat(ranking.entries().getFirst().position()).isEqualTo(1);
        }

        @Test
        @DisplayName("while open only confirmed bids are read")
        void ranking_should_readConfirmedBids_whileOpen() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, VISIBLE_END);
            rows();

            service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME, STUDENT_ROLES);

            verify(bids).findRankingRows(TestOrganizations.ORG_A, AUCTION_ID, AuctionBidStatus.confirmed());
        }
    }

    @Nested
    @DisplayName("a student where others stay hidden")
    class SealedStudent {

        @Test
        @DisplayName("a blind auction answers only the own row, with no position, total nor missing coins")
        void blind_should_exposeOnlyTheOwnRow() {
            auction(AuctionStatus.OPEN, AuctionMode.BLIND, VISIBLE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertOnlyOwnRow(ranking, AuctionMode.BLIND);
        }

        @Test
        @DisplayName("the final blind phase of a visible auction hides the others as a blind one")
        void finalBlindPhase_should_exposeOnlyTheOwnRow() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, FINAL_PHASE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertOnlyOwnRow(ranking, AuctionMode.VISIBLE);
        }

        @Test
        @DisplayName("a visible auction past its end that did not close yet stays hidden")
        void pastEndBeforeClosing_should_stayHidden() {
            auction(AuctionStatus.OPEN, AuctionMode.VISIBLE, LocalDateTime.parse("2026-10-19T11:00:00"));
            rows(row(ME, "120", "2026-10-19T10:30:00"), row("s-valentina", "150", "2026-10-19T10:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertOnlyOwnRow(ranking, AuctionMode.VISIBLE);
        }

        @Test
        @DisplayName("a blind auction stays hidden once concluded")
        void concludedBlind_should_stayHidden() {
            auction(AuctionStatus.CLOSED, AuctionMode.BLIND, VISIBLE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertOnlyOwnRow(ranking, AuctionMode.BLIND);
        }

        @Test
        @DisplayName("a student that did not bid gets an empty ranking in a blind auction, and no roster read")
        void blind_should_beEmpty_whenTheCallerDidNotBid() {
            auction(AuctionStatus.OPEN, AuctionMode.BLIND, VISIBLE_END);
            rows(row("s-valentina", "150", "2026-10-19T11:40:00"));

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries()).isEmpty();
            assertThat(ranking.totalBidders()).isNull();
            assertThat(ranking.myAmount()).isNull();
            verifyNoInteractions(names);
        }

        private void assertOnlyOwnRow(AuctionRankingDto ranking, AuctionMode mode) {
            assertThat(ranking.mode()).isEqualTo(mode);
            assertThat(ranking.totalBidders()).isNull();
            assertThat(ranking.myPosition()).isNull();
            assertThat(ranking.missingToLead()).isNull();
            assertThat(ranking.myAmount()).isEqualByComparingTo("120");
            assertThat(ranking.entries()).hasSize(1);
            AuctionRankingDto.Entry own = ranking.entries().getFirst();
            assertThat(own.me()).isTrue();
            assertThat(own.position()).isNull();
            assertThat(own.displayName()).isEqualTo("Ana P.");
            assertThat(own.amount()).isEqualByComparingTo("120");
        }
    }

    @Nested
    @DisplayName("a concluded visible auction")
    class Concluded {

        @Test
        @DisplayName("shows the full ranking and also reads the released bids of the losers")
        void closed_should_showTheFullRanking() {
            auction(AuctionStatus.CLOSED, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::position).containsExactly(1, 2);
            assertThat(ranking.myPosition()).isEqualTo(2);
            verify(bids).findRankingRows(TestOrganizations.ORG_A, AUCTION_ID, Set.of(AuctionBidStatus.ACTIVE,
                    AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING, AuctionBidStatus.RELEASED,
                    AuctionBidStatus.CHARGED));
        }

        @Test
        void resolvedTie_should_putTheDrawnWinnerFirst_andNotSuggestAnotherBid() {
            AuctionEntity auction = auction(AuctionStatus.CLOSED, AuctionMode.VISIBLE, VISIBLE_END);
            auction.setWinnerBidId(2L);
            rows(row(1L, ME, "150", "2026-10-19T11:00:00"),
                    row(2L, "s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::displayName)
                    .containsExactly("Valentina C.", "Ana P.");
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::position).containsExactly(1, 2);
            assertThat(ranking.myPosition()).isEqualTo(2);
            assertThat(ranking.missingToLead()).isNull();
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
        void nonOpen_should_notSuggestAnotherBid(AuctionStatus status) {
            auction(status, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row(ME, "100", "2026-10-19T11:00:00"),
                    row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            assertThat(service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME, STUDENT_ROLES)
                    .missingToLead()).isNull();
        }

        @ParameterizedTest
        @EnumSource(value = AuctionStatus.class, names = {"EVALUATING_WINNER", "CONFIRMING_LEDGER",
                "CREDITING_ITEM", "RELEASING_LOSERS", "FAILED_SETTLEMENT", "CLOSED"})
        void concludedVisible_should_showTheRanking_evenToANonBidder(AuctionStatus status) {
            auction(status, AuctionMode.VISIBLE, VISIBLE_END);
            rows(row("s-carla", "100", "2026-10-19T11:00:00"),
                    row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES);

            assertThat(ranking.totalBidders()).isEqualTo(2);
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::displayName)
                    .containsExactly("Valentina C.", "Carla");
            assertThat(ranking.myAmount()).isNull();
        }

        @Test
        @DisplayName("a cancelled auction reads only the confirmed bids its cancellation already released")
        void cancelled_should_readConfirmedBidsOnly() {
            auction(AuctionStatus.CANCELLED, AuctionMode.VISIBLE, VISIBLE_END);
            rows();

            service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME, STUDENT_ROLES);

            verify(bids).findRankingRows(TestOrganizations.ORG_A, AUCTION_ID, AuctionBidStatus.confirmed());
        }
    }

    @Nested
    @DisplayName("course staff")
    class Staff {

        @Test
        @DisplayName("sees every row with full names and positions, also in a blind auction, with no own data")
        void staff_should_seeTheFullRankingInABlindAuction() {
            auction(AuctionStatus.OPEN, AuctionMode.BLIND, VISIBLE_END);
            rows(row(ME, "120", "2026-10-19T11:30:00"), row("s-valentina", "150", "2026-10-19T11:40:00"));
            roster();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, PROFESSOR,
                    PROFESSOR_ROLES);

            assertThat(ranking.mode()).isEqualTo(AuctionMode.BLIND);
            assertThat(ranking.totalBidders()).isEqualTo(2);
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::displayName)
                    .containsExactly("Valentina Cabrera", "Ana Pérez");
            assertThat(ranking.entries()).extracting(AuctionRankingDto.Entry::position).containsExactly(1, 2);
            assertThat(ranking.entries()).allMatch(entry -> !entry.me());
            assertThat(ranking.myPosition()).isNull();
            assertThat(ranking.myAmount()).isNull();
            assertThat(ranking.missingToLead()).isNull();
        }

        @Test
        @DisplayName("also reads an auction that never opened, as the detail does")
        void staff_should_readAnAuctionThatNeverOpened() {
            AuctionEntity auction = auction(AuctionStatus.CANCELLED, AuctionMode.VISIBLE, VISIBLE_END);
            ReflectionTestUtils.setField(auction, "snapshotFrozen", false);
            rows();

            AuctionRankingDto ranking = service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, PROFESSOR,
                    PROFESSOR_ROLES);

            assertThat(ranking.entries()).isEmpty();
        }
    }

    @Nested
    @DisplayName("access")
    class Access {

        @Test
        @DisplayName("an auction that never opened is not found for a student")
        void neverOpened_should_beNotFoundForAStudent() {
            AuctionEntity auction = auction(AuctionStatus.CANCELLED, AuctionMode.VISIBLE, VISIBLE_END);
            ReflectionTestUtils.setField(auction, "snapshotFrozen", false);

            assertThatThrownBy(() -> service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES)).isInstanceOf(AuctionNotFoundException.class);
            verify(bids, never()).findRankingRows(any(), any(), any());
        }

        @Test
        @DisplayName("an auction outside the course is not found")
        void foreignAuction_should_beNotFound() {
            when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES)).isInstanceOf(AuctionNotFoundException.class);
        }

        @Test
        @DisplayName("a student that is not enrolled stops before the market, the auction or the bids are read")
        void notEnrolled_should_stopBeforeAnyRead() {
            doThrow(new StudentNotEnrolledException(ME, COURSE_ID)).when(memberships)
                    .requireStudent(COURSE_ID, ME);

            assertThatThrownBy(() -> service.ranking(TestOrganizations.ORG_A, COURSE_ID, AUCTION_ID, ME,
                    STUDENT_ROLES)).isInstanceOf(StudentNotEnrolledException.class);
            verifyNoInteractions(market, auctions, bids, names);
        }
    }

    @ParameterizedTest(name = "\"{0}\" -> \"{1}\" for a student")
    @CsvSource(delimiter = '|', nullValues = "NULL", value = {
            "Valentina Cabrera|Valentina C.",
            "Ana   María   Pérez|Ana P.",
            "Carla|Carla",
            "NULL|Estudiante",
            "'   '|Estudiante"})
    @DisplayName("a student sees first name and last initial; a blank name falls back")
    void displayName_should_abbreviateForAStudent(String roster, String expected) {
        assertThat(AuctionRankingService.displayName(roster, true)).isEqualTo(expected);
    }

    @Test
    @DisplayName("course staff keep the full name, with spaces collapsed")
    void displayName_should_keepTheFullNameForStaff() {
        assertThat(AuctionRankingService.displayName(" Valentina   Cabrera ", false))
                .isEqualTo("Valentina Cabrera");
    }

    private void roster() {
        when(names.of(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(ROSTER);
    }

    private void rows(AuctionRankingRow... rows) {
        when(bids.findRankingRows(any(), any(), any())).thenReturn(List.of(rows));
    }

    private static AuctionRankingRow row(String studentId, String amount, String placedAt) {
        return row(null, studentId, amount, placedAt);
    }

    private static AuctionRankingRow row(Long bidId, String studentId, String amount, String placedAt) {
        return new AuctionRankingRow() {
            @Override
            public Long getBidId() {
                return bidId;
            }

            @Override
            public String getStudentId() {
                return studentId;
            }

            @Override
            public BigDecimal getAmount() {
                return new BigDecimal(amount);
            }

            @Override
            public LocalDateTime getPlacedAt() {
                return LocalDateTime.parse(placedAt);
            }
        };
    }

    /**
     * Stores an auction of the course that opened (unless the test says otherwise).
     *
     * @param status lifecycle state
     * @param mode bidding mode
     * @param endsAt closing time; a visible auction has a final phase of five minutes before it
     * @return the stored aggregate
     */
    private AuctionEntity auction(AuctionStatus status, AuctionMode mode, LocalDateTime endsAt) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE_ID);
        auction.setCreatedBy(PROFESSOR);
        auction.setStatus(status);
        auction.setMode(mode);
        auction.setStartsAt(LocalDateTime.parse("2026-10-19T09:00:00"));
        auction.setEndsAt(endsAt);
        auction.setFinalPhaseMinutes(mode == AuctionMode.VISIBLE ? 5 : null);
        auction.setMinIncrement(BigDecimal.ONE);
        auction.setBaseAmount(BigDecimal.TEN);
        ReflectionTestUtils.setField(auction, "id", AUCTION_ID);
        ReflectionTestUtils.setField(auction, "snapshotFrozen", true);
        when(auctions.findByOrganizationIdAndIdAndCourseId(TestOrganizations.ORG_A, AUCTION_ID, COURSE_ID))
                .thenReturn(Optional.of(auction));
        return auction;
    }
}
