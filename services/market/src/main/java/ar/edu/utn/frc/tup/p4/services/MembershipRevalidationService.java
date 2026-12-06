package ar.edu.utn.frc.tup.p4.services;

/**
 * Rechecks, right before an in-flight purchase is confirmed, that the
 * membership and enrollment that authorized it are still valid (US-8403,
 * DEC-021): the cohort must still be {@code ACTIVE} and the buying student
 * must still be a {@code VALIDATED}/{@code STUDENT} member of that cohort.
 *
 * <p>When the check cannot be resolved because Cursos did not answer, no
 * decision is made: the
 * {@link ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException}
 * propagates unchanged so the caller leaves the order in flight and retries
 * later.</p>
 */
public interface MembershipRevalidationService {

    /**
     * Tells whether the membership of the order's student in the order's
     * cohort is no longer valid, so the purchase must be compensated instead
     * of confirmed.
     *
     * @param orderId identifier of the persisted order, at
     *     {@code ITEM_PROVISIONED}
     * @return {@code true} when the cohort is not {@code ACTIVE} or the
     *     student is no longer a validated member of it; {@code false} when
     *     the order is missing (nothing to compensate) or the membership is
     *     still valid
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *     when Cursos gave no decision
     */
    boolean isNoLongerValid(Long orderId);
}
