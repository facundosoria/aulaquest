package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCallOrganization;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionOpeningService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Opening sweep of scheduled auctions (US-8394 T03, Task-8410). It is not
 * transactional on purpose: the due auctions are read in the repository's own
 * short transaction, the cohort cutoff is then resolved from Cursos with no
 * transaction active, once per course and sweep, and only then does
 * {@link AuctionOpeningWriter} open each auction in a short transaction of
 * its own. The next sweep resolves every cutoff again.
 */
@Service
public class AuctionOpeningServiceImpl implements AuctionOpeningService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionOpeningServiceImpl.class);

    /** Auction persistence, for the due selection. */
    private final AuctionRepository auctions;
    /** Cohort cutoff, resolved fail closed. */
    private final CohortCutoffResolver cutoffs;
    /** Short write transaction of one opening. */
    private final AuctionOpeningWriter writer;
    /** Application time source. */
    private final Clock clock;

    /**
     * Creates the sweep.
     * @param auctionRepository auction persistence
     * @param cutoffResolver cohort cutoff source
     * @param openingWriter transactional opening of one auction
     * @param appClock application clock
     */
    public AuctionOpeningServiceImpl(AuctionRepository auctionRepository, CohortCutoffResolver cutoffResolver,
                                     AuctionOpeningWriter openingWriter, Clock appClock) {
        this.auctions = auctionRepository;
        this.cutoffs = cutoffResolver;
        this.writer = openingWriter;
        this.clock = appClock;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void openDueAuctions() {
        Map<CourseKey, CutoffLookup> lookups = new HashMap<>();
        for (AuctionEntity due : auctions.findDueScheduled(LocalDateTime.now(clock))) {
            try {
                open(due, lookups.computeIfAbsent(CourseKey.of(due), this::lookUp));
            } catch (RuntimeException ex) {
                LOGGER.warn("Auction {} could not be opened, retrying next tick: {}",
                        due.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * Resolves the cutoff of one course once for the whole sweep, keeping a
     * failure to replay it on every auction of that course. The sweep runs
     * with no HTTP request, so the lookup is run as the organization of the
     * auction: Cursos only resolves the cohort of a service caller that
     * asserts it.
     * @param key organization and course id of Mercado
     * @return the cutoff, or the failure that prevented resolving it
     */
    private CutoffLookup lookUp(CourseKey key) {
        try {
            return new CutoffLookup(CourseCallOrganization.runAs(key.organizationId(),
                    () -> cutoffs.currentCutoff(key.courseId())), null);
        } catch (RuntimeException ex) {
            return new CutoffLookup(null, ex);
        }
    }

    /**
     * Revalidates and opens one due auction. A disabled cohort or an
     * unavailable Cursos leaves it untouched for the next tick, and so does a
     * run that loses the optimistic lock to a concurrent one.
     * @param due auction read by the sweep, detached
     * @param lookup cutoff of its course, resolved once in this sweep
     */
    private void open(AuctionEntity due, CutoffLookup lookup) {
        LocalDateTime cutoff;
        try {
            cutoff = lookup.cutoff();
        } catch (CourseMarketDisabledException ex) {
            LOGGER.info("Auction {} stays scheduled: the market of course {} is disabled",
                    due.getId(), due.getCourseId());
            return;
        } catch (CourseServiceUnavailableException ex) {
            LOGGER.warn("Auction {} stays scheduled: the cohort of course {} could not be checked, "
                    + "retrying next tick: {}", due.getId(), due.getCourseId(), ex.getMessage());
            return;
        }
        try {
            AuctionOpeningWriter.Outcome outcome = writer.open(due.getId(), due.getVersion(), cutoff);
            log(due, outcome, cutoff);
        } catch (OptimisticLockingFailureException concurrent) {
            LOGGER.info("Auction {} was opened or changed by a concurrent run; skipped", due.getId());
        }
    }

    private static void log(AuctionEntity due, AuctionOpeningWriter.Outcome outcome, LocalDateTime cutoff) {
        switch (outcome) {
            case OPENED -> LOGGER.info("Auction {} opened", due.getId());
            case TEMPLATE_INACTIVE -> LOGGER.info("Auction {} stays scheduled: base template {} is not active",
                    due.getId(), due.getItemSnapshot() == null ? null : due.getItemSnapshot().getTemplateId());
            case WINDOW_EXPIRED -> LOGGER.info("Auction {} stays scheduled: {} minutes from now end after "
                    + "the cohort cutoff {}", due.getId(), due.getDurationMinutes(), cutoff);
            case HOLD_TTL_EXCEEDED -> LOGGER.warn("Auction {} stays scheduled: {} minutes need a bid hold longer "
                    + "than market.auctions.hold-max-ttl", due.getId(), due.getDurationMinutes());
            default -> LOGGER.info("Auction {} is no longer due as read; skipped", due.getId());
        }
    }

    /**
     * Course of one organization, the key of the memo of a sweep: the same course id
     * of two organizations is two courses.
     * @param organizationId organization of the auction
     * @param courseId course id of Mercado
     */
    private record CourseKey(UUID organizationId, String courseId) {

        /**
         * Keys an auction by its organization and course.
         * @param auction due auction
         * @return the key of its course
         */
        static CourseKey of(AuctionEntity auction) {
            return new CourseKey(auction.getOrganizationId(), auction.getCourseId());
        }
    }

    /**
     * Outcome of one cutoff resolution, kept only for the sweep that made it.
     * @param resolved the cutoff, when it was resolved
     * @param failure what prevented resolving it, otherwise
     */
    private record CutoffLookup(LocalDateTime resolved, RuntimeException failure) {

        /**
         * Returns the resolved cutoff, or throws the failure again.
         * @return the cohort cutoff
         */
        LocalDateTime cutoff() {
            if (failure != null) {
                throw failure;
            }
            return resolved;
        }
    }
}
