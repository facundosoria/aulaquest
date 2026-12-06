package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;

import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationLimits.normalizeDuration;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.SECONDS_PER_MINUTE;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.isActive;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.ownDeadline;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.secondsUntil;

/**
 * Wires the management write paths to {@link OfferPublicationPolicy}
 * (Task #9331): publish, the professor edit and both status endpoints.
 * Every write path passes the current cohort cutoff, resolved fail closed by
 * {@link CohortCutoffResolver} before the offer row is locked.
 */
@Component
public class OfferPublicationEditor {

    /**
     * Publication lifecycle rules.
     */
    private final OfferPublicationPolicy policy;

    /**
     * Current cohort cutoff source.
     */
    private final CohortCutoffResolver cutoffResolver;

    /**
     * Rejects TTL boosts while their flag is off (US-7697 T01).
     */
    private final TtlBoostPolicy ttlBoostPolicy;

    /**
     * Application time source.
     */
    private final Clock clock;

    /**
     * Constructs the editor.
     *
     * @param publicationPolicy publication lifecycle rules
     * @param resolver current cohort cutoff source
     * @param boostPolicy TTL boost flag guard
     * @param appClock application clock
     */
    public OfferPublicationEditor(OfferPublicationPolicy publicationPolicy, CohortCutoffResolver resolver,
                                  TtlBoostPolicy boostPolicy, Clock appClock) {
        this.policy = publicationPolicy;
        this.cutoffResolver = resolver;
        this.ttlBoostPolicy = boostPolicy;
        this.clock = appClock;
    }

    /**
     * Resolves the current cohort cutoff of a course, failing closed.
     *
     * @param courseId course id of Mercado
     * @return current cutoff in the application clock's zone
     */
    public LocalDateTime currentCutoff(String courseId) {
        return cutoffResolver.currentCutoff(courseId);
    }

    /**
     * Initializes a new offer; an omitted {@code active} keeps it active.
     *
     * @param offer new offer
     * @param active requested state, null for active
     * @param minutes requested duration, null or 0 until the cutoff
     * @param cutoff current cohort cutoff
     */
    public void create(CourseCatalogOfferEntity offer, Boolean active, Integer minutes, LocalDateTime cutoff) {
        policy.create(offer, !Boolean.FALSE.equals(active), minutes, cutoff);
    }

    /**
     * Activates or pauses an offer. An expired offer is rejected before the
     * TTL boost flag is checked (D12).
     *
     * @param offer locked offer
     * @param active requested state
     * @param cutoff current cohort cutoff
     */
    public void applyStatus(CourseCatalogOfferEntity offer, boolean active, LocalDateTime cutoff) {
        if (!active) {
            policy.pause(offer, cutoff);
            return;
        }
        if (!isActive(offer) && !policy.evaluateExpiry(offer, cutoff)) {
            ttlBoostPolicy.requirePublishable(offer.getItemType(), offer.getBoostMode());
        }
        policy.activate(offer, cutoff);
    }

    /**
     * Applies the publication part of a professor edit. A sent duration key
     * marks an edit save (decision 17): a different duration restarts, an
     * equal one re-snapshots the cutoff unless a restart is requested. A
     * request without that key neither re-snapshots nor restarts unless
     * {@code restart_publication} is true.
     *
     * @param offer locked offer
     * @param request edit request
     * @param cutoff current cohort cutoff
     */
    public void applyEdit(CourseCatalogOfferEntity offer, CatalogOfferUpdateDto request, LocalDateTime cutoff) {
        boolean edit = request.hasPublicationDuration();
        Integer minutes = request.getPublicationDurationMinutes();
        if (edit && !Objects.equals(normalizeDuration(minutes), offer.getPublicationDurationMinutes())) {
            policy.changeDuration(offer, minutes, cutoff);
        } else if (Boolean.TRUE.equals(request.getRestartPublication())) {
            policy.restart(offer, cutoff);
        } else if (edit) {
            policy.snapshotOnEdit(offer, cutoff);
        }
        if (request.getActive() != null) {
            applyStatus(offer, request.getActive(), cutoff);
        }
        policy.evaluateExpiry(offer, cutoff);
    }

    /**
     * Read model of the publication for the management response.
     *
     * @param offer offer to describe
     * @param cutoff current cohort cutoff, null when not resolved
     * @return publication view
     */
    public PublicationView describe(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        LocalDateTime expiredAt = offer.getPublicationExpiredAt();
        LocalDateTime expiresAt = offer.isEffectivelyActive() ? policy.effectiveDeadline(offer, cutoff) : null;
        return new PublicationView(expiresAt, offer.getPublicationDurationMinutes(),
                remainingMinutes(offer, expiredAt), expiredAt);
    }

    /**
     * Own balance in whole minutes rounded down.
     *
     * @param offer offer to describe
     * @param expiredAt final expiry marker, may be null
     * @return minutes left, 0 once expired, null without own duration
     */
    private Long remainingMinutes(CourseCatalogOfferEntity offer, LocalDateTime expiredAt) {
        if (offer.getPublicationDurationMinutes() == null) {
            return null;
        }
        if (expiredAt != null) {
            return 0L;
        }
        Long seconds = isActive(offer)
                ? secondsUntil(ownDeadline(offer), LocalDateTime.now(clock))
                : offer.getPublicationRemainingSeconds();
        return seconds == null ? null : Math.max(0L, seconds / SECONDS_PER_MINUTE);
    }

    /**
     * Publication fields of the management response.
     *
     * @param expiresAt effective deadline of an active offer
     * @param durationMinutes configured duration in minutes
     * @param remainingMinutes own balance in whole minutes
     * @param expiredAt final expiry instant
     */
    public record PublicationView(LocalDateTime expiresAt, Integer durationMinutes, Long remainingMinutes,
                                  LocalDateTime expiredAt) {
    }
}
