package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionRankingDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionPhase;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRankingRow;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ranking of one auction of a course: one row per student, from the current
 * confirmed bid. It is a deliberate, scoped exception to the privacy rule of
 * {@link AuctionQueryService#getById}, which never shows other students'
 * offers: a student sees the amounts of the others only in a visible auction
 * outside its final blind phase ("ofertas a la vista"), or once it concluded.
 *
 * <p>In a blind auction, and in the final blind phase of a visible one (the
 * same phase policy that freezes the best bid of the listing), a student gets
 * only the own row, without a position, because a position would leak
 * amounts. Course staff and ADMIN see the full ranking in every mode and
 * phase, as they already read every amount in the bid history.</p>
 *
 * <p>Equal amounts share a position: the close does not rank by arrival but
 * draws the winner among the bids tied at the top (DEC-014), so the order of
 * placement is shown only inside a tie, to keep the list stable. Once the
 * winner is resolved, that bid receives the first position on its own.</p>
 */
@Service
@RequiredArgsConstructor
public class AuctionRankingService {

    /** Largest number of rows the answer carries. */
    static final int MAX_ENTRIES = 100;

    /** Name shown when the roster does not resolve a student. */
    static final String UNKNOWN_NAME = "Estudiante";

    /** Step that beats a leader when the auction has no increment: the coin is whole. */
    private static final BigDecimal WHOLE_COIN = BigDecimal.ONE;

    /**
     * Bid states that still rank once the bidding ended. The repository
     * requires a loser settlement step for released bids, so expired holds
     * that never reached settlement do not reappear. Charged losers also rank.
     */
    private static final Set<AuctionBidStatus> ENDED_STATES = EnumSet.of(AuctionBidStatus.ACTIVE,
            AuctionBidStatus.OUTBID, AuctionBidStatus.WINNING, AuctionBidStatus.RELEASED, AuctionBidStatus.CHARGED);

    /** Membership gate, shared with the single-auction read. */
    private final AuctionQueryService access;

    /** Cohort market availability guard. */
    private final CourseMarketAvailabilityService market;

    /** Auction persistence. */
    private final AuctionRepository auctions;

    /** Current bids of the auction. */
    private final AuctionBidRepository bids;

    /** Display names of the course roster. */
    private final CohortStudentNames studentNames;

    /** Application clock that judges the phase. */
    private final Clock clock;

    /**
     * Reads the ranking of one auction of the course for one authorized identity.
     * A student reads it only once the auction opened, as the single-auction read.
     *
     * @param organizationId organization of the caller; foreign auctions are not found
     * @param courseId cohort the auction must belong to
     * @param auctionId auction identifier
     * @param userId gateway identity of the caller
     * @param roles authenticated roles of the caller
     * @return the ranking under the visibility rules of the viewer, never {@code null}
     * @throws AuctionNotFoundException when the auction is not in the course or in the
     *     organization of the caller, or never opened for a student
     */
    @Transactional(readOnly = true)
    public AuctionRankingDto ranking(UUID organizationId, String courseId, UUID auctionId, String userId,
                                     Set<UserRole> roles) {
        boolean studentView = access.authorize(courseId, userId, roles);
        market.requireEnabled(courseId, userId);
        AuctionEntity auction = auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .filter(found -> !studentView || AuctionQueryService.wasOpened(found))
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en el curso " + courseId));
        List<Ranked> ranked = rank(bids.findRankingRows(organizationId, auctionId, countedStates(auction)),
                auction.getWinnerBidId());
        boolean sealed = studentView && isSealed(auction, LocalDateTime.now(clock));
        Ranked mine = studentView ? ranked.stream().filter(row -> row.studentId().equals(userId)).findFirst()
                .orElse(null) : null;
        List<Ranked> shown = sealed ? (mine == null ? List.of() : List.of(mine))
                : ranked.stream().limit(MAX_ENTRIES).toList();
        Map<String, String> names = shown.isEmpty() ? Map.of() : studentNames.of(organizationId, courseId);
        List<AuctionRankingDto.Entry> entries = shown.stream()
                .map(row -> new AuctionRankingDto.Entry(sealed ? null : row.position(),
                        displayName(names.get(row.studentId()), studentView), row.amount(), row.placedAt(),
                        isMine(row, mine)))
                .toList();
        if (sealed) {
            return new AuctionRankingDto(auction.getMode(), null, null, amountOf(mine), placedAtOf(mine), null,
                    entries);
        }
        return new AuctionRankingDto(auction.getMode(), ranked.size(), mine == null ? null : mine.position(),
                amountOf(mine), placedAtOf(mine), missingToLead(auction, ranked, mine), entries);
    }

    /**
     * Picks the bid states that rank: the confirmed ones while the auction is
     * open, plus the released ones once it ended (a cancelled auction keeps
     * only the confirmed ones, which its cancellation already released).
     *
     * @param auction auction to rank
     * @return the bid states to read
     */
    private static Set<AuctionBidStatus> countedStates(AuctionEntity auction) {
        boolean concluded = auction.getStatus() != AuctionStatus.OPEN && auction.getStatus() != AuctionStatus.CANCELLED;
        return concluded ? ENDED_STATES : AuctionBidStatus.confirmed();
    }

    /**
     * Tells whether a student may not compare amounts: a blind auction always,
     * a visible one from its final blind phase until it concluded.
     *
     * @param auction auction to judge
     * @param now single instant read from the clock for the request
     * @return {@code true} when the others' amounts and positions stay hidden
     */
    private static boolean isSealed(AuctionEntity auction, LocalDateTime now) {
        return auction.getMode() != AuctionMode.VISIBLE
                || auction.getStatus() == AuctionStatus.OPEN
                && AuctionPhasePolicy.phaseAt(auction, now) != AuctionPhase.VISIBLE;
    }

    /**
     * Tells whether a ranking row is the caller's.
     *
     * @param row ranking row
     * @param mine row of the caller, {@code null} without a bid
     * @return {@code true} when both rows belong to the same student
     */
    private static boolean isMine(Ranked row, Ranked mine) {
        return mine != null && row.studentId().equals(mine.studentId());
    }

    /**
     * Orders the bids by amount, best first, then by confirmation time and
     * student for a stable list, and gives equal amounts the same position.
     *
     * @param rows current bids, one per student
     * @param winnerBidId resolved winner, or null while bidding
     * @return the bids with their position, with the resolved winner first
     */
    private static List<Ranked> rank(List<AuctionRankingRow> rows, Long winnerBidId) {
        List<AuctionRankingRow> sorted = rows.stream()
                .sorted(Comparator.comparing((AuctionRankingRow row) -> isWinner(row, winnerBidId)).reversed()
                        .thenComparing(AuctionRankingRow::getAmount, Comparator.reverseOrder())
                        .thenComparing(AuctionRankingRow::getPlacedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(AuctionRankingRow::getStudentId))
                .toList();
        List<Ranked> ranked = new ArrayList<>(sorted.size());
        for (int index = 0; index < sorted.size(); index++) {
            AuctionRankingRow row = sorted.get(index);
            boolean tied = index > 0 && !isWinner(sorted.get(index - 1), winnerBidId)
                    && row.getAmount().compareTo(sorted.get(index - 1).getAmount()) == 0;
            int position = tied ? ranked.get(index - 1).position() : index + 1;
            ranked.add(new Ranked(row.getStudentId(), row.getAmount(), row.getPlacedAt(), position));
        }
        return ranked;
    }

    /**
     * @param row current bid
     * @param winnerBidId resolved winner
     * @return whether this row won the auction
     */
    private static boolean isWinner(AuctionRankingRow row, Long winnerBidId) {
        return winnerBidId != null && winnerBidId.equals(row.getBidId());
    }

    /**
     * Computes the coins the caller needs to take the first place: the best
     * amount plus the minimum increment (a whole coin when there is none),
     * minus the caller's amount, rounded up. A caller that already leads alone
     * needs none.
     *
     * @param auction auction whose increment applies
     * @param ranked every current bid, best first
     * @param mine the caller's bid, {@code null} when it has none
     * @return the missing coins, {@code null} outside OPEN, when leading or
     *     without a bid
     */
    private static Long missingToLead(AuctionEntity auction, List<Ranked> ranked, Ranked mine) {
        if (mine == null || auction.getStatus() != AuctionStatus.OPEN) {
            return null;
        }
        BigDecimal top = ranked.getFirst().amount();
        long atTop = ranked.stream().filter(row -> row.amount().compareTo(top) == 0).count();
        if (mine.amount().compareTo(top) == 0 && atTop == 1) {
            return null;
        }
        BigDecimal increment = auction.getMinIncrement();
        BigDecimal step = increment == null || increment.signum() <= 0 ? WHOLE_COIN : increment;
        return top.add(step).subtract(mine.amount()).setScale(0, RoundingMode.CEILING).longValueExact();
    }

    /**
     * Names a student: a student sees first name and last initial, course
     * staff the full name; an unresolved or blank name falls back to a
     * generic one.
     *
     * @param rosterName name of the Cursos roster, possibly {@code null}
     * @param abbreviate {@code true} for a student viewer
     * @return the name to show, never {@code null}
     */
    static String displayName(String rosterName, boolean abbreviate) {
        String name = rosterName == null ? "" : rosterName.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            return UNKNOWN_NAME;
        }
        int lastSpace = name.lastIndexOf(' ');
        if (!abbreviate || lastSpace < 0) {
            return name;
        }
        String initial = name.substring(lastSpace + 1, lastSpace + 2).toUpperCase(Locale.ROOT);
        return name.substring(0, name.indexOf(' ')) + " " + initial + ".";
    }

    private static BigDecimal amountOf(Ranked row) {
        return row == null ? null : row.amount();
    }

    private static LocalDateTime placedAtOf(Ranked row) {
        return row == null ? null : row.placedAt();
    }

    /**
     * One current bid with its position.
     *
     * @param studentId bidding student
     * @param amount confirmed total
     * @param placedAt moment the total was confirmed
     * @param position position, equal for tied amounts
     */
    private record Ranked(String studentId, BigDecimal amount, LocalDateTime placedAt, int position) {
    }
}
