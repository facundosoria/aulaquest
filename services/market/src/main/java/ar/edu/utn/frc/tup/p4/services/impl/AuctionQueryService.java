package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResultDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AuctionNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionPhase;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.BestBidVisibility;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBestBidView;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.DecimalNode;
import tools.jackson.databind.node.NullNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Read side of the auction routes (US-5347 T04): the open, unexpired auctions
 * of one course, ordered by nearest close.
 *
 * <p>Identity comes from the gateway headers the filter already resolved, so
 * this facade reuses the shared membership and market gates before reading:
 * an enrolled student needs read membership, a professor needs read access,
 * ADMIN bypasses the assignment, and the cohort market must be enabled
 * (CA8). The query takes its boundary from the injected {@link Clock}, and
 * the repository itself excludes reached {@code ends_at} even when the
 * closure job has not run (CA9).</p>
 *
 * <p>It also reads one auction by its identifier (US-8397 / Task-12134) with
 * the same gates: the auction stays readable once it is no longer open, a
 * student never sees one still in preparation, and the read neither changes
 * the auction nor triggers its closure.</p>
 *
 * <p>The phase of each auction ({@link AuctionPhasePolicy}) drives the best bid
 * (US-8396 T01): staff get the live best; a student gets the live best in the
 * visible phase, the best frozen at the start of the final blind phase
 * ({@link AuctionFrozenBestBid}) inside it, and none in a blind auction.</p>
 */
@Service
@RequiredArgsConstructor
public class AuctionQueryService {

    /**
     * Course assignment guard shared with the launch route.
     */
    private final CourseMembershipService memberships;

    /**
     * Cohort market availability guard shared with the launch route.
     */
    private final CourseMarketAvailabilityService market;

    /**
     * Auction persistence read without clock or transition side effects.
     */
    private final AuctionRepository auctions;

    /**
     * Confirmed bid reads that feed the live best bid of the projection.
     */
    private final AuctionBidRepository bids;

    /**
     * Builds the result block under the visibility rules of the viewer.
     */
    private final AuctionResultReader results;

    /**
     * Best bid frozen at the start of the final blind phase, read only for a
     * student in that phase and never for staff.
     */
    private final AuctionFrozenBestBid frozenBestBid;

    /**
     * Application clock that judges opening, closing and the final phase.
     */
    private final Clock clock;

    /**
     * Lists the open auctions of one course for one authorized identity.
     *
     * @param organizationId organization of the caller; only its auctions are listed
     * @param courseId cohort whose auctions are listed
     * @param userId   gateway identity of the caller
     * @param roles    authenticated roles of the caller
     * @return the open auctions ordered by nearest close, never {@code null}
     */
    public List<AuctionListItemDto> listOpen(UUID organizationId, String courseId, String userId,
                                             Set<UserRole> roles) {
        boolean staffView = !authorize(courseId, userId, roles);
        market.requireEnabled(courseId, userId);
        LocalDateTime now = LocalDateTime.now(clock);
        List<Projected> page = auctions.findOpenByCourseId(organizationId, courseId, now).stream()
                .map(auction -> project(auction, now, staffView))
                .toList();
        Map<UUID, BigDecimal> live = liveBest(organizationId, liveIds(page));
        Map<UUID, BigDecimal> frozen = frozenBest(page);
        return page.stream()
                .map(item -> AuctionListItemDto.from(item.auction(),
                        bestBid(item.visibility(), live.get(item.auction().getId()),
                                frozen.get(item.auction().getId())),
                        inFinalPhase(item.phase())))
                .toList();
    }

    /**
     * Listing items of a page of staff auctions: an open one carries the live
     * best bid and the final phase flag, as {@link #listOpen} shows them to
     * staff; any other state carries neither.
     *
     * @param organizationId organization of the auctions
     * @param page page of auctions of one course
     * @return the page as listing items
     */
    public Page<AuctionListItemDto> staffItems(UUID organizationId, Page<AuctionEntity> page) {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<UUID, Projected> open = page.stream()
                .filter(auction -> auction.getStatus() == AuctionStatus.OPEN)
                .collect(Collectors.toMap(AuctionEntity::getId, auction -> project(auction, now, true)));
        Map<UUID, BigDecimal> live = liveBest(organizationId, liveIds(open.values()));
        return page.map(auction -> {
            Projected item = open.get(auction.getId());
            return item == null ? AuctionListItemDto.from(auction, null, null)
                    : AuctionListItemDto.from(auction, bestBid(item.visibility(), live.get(auction.getId()), null),
                            inFinalPhase(item.phase()));
        });
    }

    /**
     * Reads one auction of the course for one authorized identity. A student reads it
     * only once it actually opened, so an auction cancelled before opening stays
     * hidden; course staff and ADMIN read it in any state. Only an open auction
     * carries the listing facts (best offer and final phase), with the same role- and
     * phase-aware best bid as the listing: staff get the live best amount, a student
     * gets the live best before the final phase, the best frozen at its start inside
     * it, and none in a blind auction. The result block follows the visibility rules
     * of the viewer (D4) and is {@code null} while the auction is in preparation.
     * Everything is read in one repeatable-read snapshot, so a concurrent settlement
     * callback cannot mix an old auction state with newer steps.
     *
     * @param organizationId organization of the caller; foreign auctions are
     *     not found
     * @param courseId  cohort the auction must belong to
     * @param auctionId auction identifier
     * @param userId    gateway identity of the caller
     * @param roles     authenticated roles of the caller
     * @return the auction detail, never {@code null}
     * @throws AuctionNotFoundException when the auction is not in the course or in
     *     the organization of the caller, or never opened for a student
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AuctionDetailDto getById(UUID organizationId, String courseId, UUID auctionId, String userId,
                                    Set<UserRole> roles) {
        boolean studentView = authorize(courseId, userId, roles);
        boolean staffView = !studentView;
        market.requireEnabled(courseId, userId);
        AuctionEntity auction = auctions.findByOrganizationIdAndIdAndCourseId(organizationId, auctionId, courseId)
                .filter(found -> !studentView || wasOpened(found))
                .orElseThrow(() -> new AuctionNotFoundException("La subasta no existe en el curso " + courseId));
        AuctionResultDto result = results.read(auction, studentView, userId);
        if (auction.getStatus() != AuctionStatus.OPEN) {
            return AuctionDetailDto.from(auction, null, null, result);
        }
        Projected item = project(auction, LocalDateTime.now(clock), staffView);
        Map<UUID, BigDecimal> live = liveBest(organizationId, liveIds(List.of(item)));
        Map<UUID, BigDecimal> frozen = frozenBest(List.of(item));
        return AuctionDetailDto.from(auction,
                 bestBid(item.visibility(), live.get(auction.getId()), frozen.get(auction.getId())),
                inFinalPhase(item.phase()), result);
    }

    /**
     * Tells whether the auction ever opened, from the persisted opening
     * marker: the snapshot is frozen by the launch or the opening and stays
     * frozen after a cancellation, while an auction cancelled in preparation
     * never froze it.
     *
     * @param auction persisted aggregate
     * @return {@code true} when the auction opened at some point
     */
    static boolean wasOpened(AuctionEntity auction) {
        return auction.isSnapshotFrozen();
    }

    /**
     * Applies the listing membership rules: ADMIN bypasses the assignment,
     * a student needs read membership and a professor or manager needs read access
     * matching the gateway role.
     *
     * @param courseId cohort to consult
     * @param userId   gateway identity of the caller
     * @param roles    authenticated roles of the caller
     * @return {@code true} when the caller reads as a student, {@code false}
     *         for course staff and ADMIN
     */
    boolean authorize(String courseId, String userId, Set<UserRole> roles) {
        if (roles.contains(UserRole.ADMIN)) {
            return false;
        }
        if (roles.contains(UserRole.STUDENT)) {
            memberships.requireStudent(courseId, userId);
            return true;
        }
        AuctionStaffGate.require(memberships, courseId, userId, roles, CourseAccessLevel.READ,
                "Consultar las subastas abiertas requiere estudiante o profesor del curso.");
        return false;
    }

    /**
     * Judges one auction at the instant of the request: its phase and
     * which best bid the caller may see.
     *
     * @param auction   persisted open auction
     * @param now       single instant read from the clock for the request
     * @param staffView {@code true} for course staff and ADMIN
     * @return the auction with its phase and best-bid visibility
     */
    private static Projected project(AuctionEntity auction, LocalDateTime now, boolean staffView) {
        AuctionPhase phase = AuctionPhasePolicy.phaseAt(auction, now);
        return new Projected(auction, phase, BestBidVisibility.of(phase, staffView));
    }

    /**
     * Collects the auctions that show a live best bid, the only ones whose
     * amount is read, so a hidden amount is never loaded.
     *
     * @param items projected auctions of the request
     * @return identifiers of the auctions with a live best bid
     */
    private static List<UUID> liveIds(Collection<Projected> items) {
        return items.stream()
                .filter(item -> item.visibility() == BestBidVisibility.LIVE)
                .map(item -> item.auction().getId())
                .toList();
    }

    /**
     * Reads the highest confirmed amount of every given auction in a single
     * query, and none when there is no auction to look up.
     *
     * @param organizationId organization of the auctions
     * @param ids auctions that show a live best bid
     * @return the best amount by auction; an auction without a confirmed bid
     *         is absent
     */
    private Map<UUID, BigDecimal> liveBest(UUID organizationId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return bids.findBestAmounts(organizationId, ids, AuctionBidStatus.confirmed()).stream()
                .collect(Collectors.toMap(AuctionBestBidView::getAuctionId,
                        AuctionBestBidView::getAmount));
    }

    /**
     * Reads the best bid frozen at the start of the final blind phase of
     * every auction that shows it, one lookup per such auction. Staff and
     * BLIND students never reach it, so they issue no revision read.
     *
     * @param items projected auctions of the request
     * @return the frozen best amount by auction; an auction with no revision
     *         before its final phase is absent
     */
    private Map<UUID, BigDecimal> frozenBest(Collection<Projected> items) {
        return items.stream()
                .filter(item -> item.visibility() == BestBidVisibility.FROZEN)
                .flatMap(item -> frozenBestBid.of(item.auction()).stream()
                        .map(amount -> Map.entry(item.auction().getId(), amount)))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /**
     * Maps the visibility and the amounts to the best offer node: the key is
     * omitted when hidden, a JSON null node stands for a caller that may see
     * the bid but has no amount to show, and the amount is kept as stored.
     * Each visibility reads only its own amount, so a frozen auction never
     * shows the live one.
     *
     * @param visibility which best bid the caller may see
     * @param live       best confirmed amount, {@code null} when none counts
     * @param frozen     best amount frozen at the start of the final blind
     *                   phase, {@code null} when no revision preceded it
     * @return {@code null} when hidden, a JSON null node when the caller may see
     *         the bid but there is no amount, or the amount as a number
     */
    private static JsonNode bestBid(BestBidVisibility visibility, BigDecimal live, BigDecimal frozen) {
        return switch (visibility) {
            case HIDDEN -> null;
            case LIVE -> amount(live);
            case FROZEN -> amount(frozen);
        };
    }

    /**
     * Renders one amount as a node, an empty node when there is none.
     *
     * @param value amount as stored, {@code null} when there is none
     * @return an empty node or the amount as a number
     */
    private static JsonNode amount(BigDecimal value) {
        return value == null ? NullNode.getInstance() : DecimalNode.valueOf(value);
    }

    /**
     * Maps the phase to the final blind flag of the listing; a blind auction
     * is blind all along and has no final phase.
     *
     * @param phase phase of the auction at the instant of the request
     * @return {@code true} in the final blind phase, {@code false} in the
     *         visible one, {@code null} when the auction has no final phase
     */
    private static Boolean inFinalPhase(AuctionPhase phase) {
        return switch (phase) {
            case BLIND -> null;
            case FINAL_BLIND -> Boolean.TRUE;
            case VISIBLE -> Boolean.FALSE;
        };
    }

    /**
     * One auction judged at the instant of the request.
     *
     * @param auction    persisted open auction
     * @param phase      phase of the auction at that instant
     * @param visibility which best bid the caller may see
     */
    private record Projected(AuctionEntity auction, AuctionPhase phase,
                             BestBidVisibility visibility) {
    }

    /**
     * Applies the shared inclusive boundary of a visible auction's final
     * phase, delegating the boundary computation on {@link AuctionPhasePolicy}.
     * A blind auction, or a visible one without both the end and the final
     * phase minutes, has no computable final phase and answers {@code false}.
     *
     * @param auction auction whose final phase is judged
     * @param now current UTC local date-time
     * @return true from {@code ends_at - final_phase_minutes}, inclusive
     */
    public static boolean isVisibleFinalPhase(AuctionEntity auction, LocalDateTime now) {
        return AuctionPhasePolicy.finalPhaseStart(auction)
                .map(start -> !now.isBefore(start))
                .orElse(false);
    }
}
