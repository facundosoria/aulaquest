package ar.edu.utn.frc.tup.p4.repositories;

/**
 * Orders of the whole platform grouped by course, offer, status and
 * cancellation reason, read in a single query by
 * {@link OrderRepository#summarizePlatformSales} (issue #272).
 */
public interface PlatformOrderSalesView extends OrderSalesView {

    /**
     * Course the grouped orders were placed in.
     *
     * @return course cohort identifier
     */
    String getCourseId();
}
