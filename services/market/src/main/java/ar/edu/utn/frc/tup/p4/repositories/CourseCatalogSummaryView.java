package ar.edu.utn.frc.tup.p4.repositories;

import java.time.LocalDateTime;

/**
 * Aggregated catalog figures of one course cohort, read in a single grouped
 * query by {@link CourseCatalogOfferRepository#summarizeByCourseIds}.
 */
public interface CourseCatalogSummaryView {

    /**
     * Course cohort identifier the figures belong to.
     *
     * @return course cohort identifier
     */
    String getCourseId();

    /**
     * Offers currently published in the storefront: active, not deleted
     * and not expired.
     *
     * @return number of published offers
     */
    Long getActiveOffers();

    /**
     * Offers not deleted but not published: paused by the professor or expired.
     *
     * @return number of unpublished offers
     */
    Long getInactiveOffers();

    /**
     * Most recent update of any non-deleted offer of the course.
     *
     * @return last update timestamp
     */
    LocalDateTime getLastUpdatedAt();
}
