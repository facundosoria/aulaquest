package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OrderCreditRetryEntity;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Repository of the credit command resends (tpi-market#427).
 */
public interface OrderCreditRetryRepository extends JpaRepository<OrderCreditRetryEntity, Long> {

    /**
     * Finds the resends that are due, oldest first.
     *
     * @param now current moment
     * @param limit maximum number of rows
     * @return the due rows
     */
    List<OrderCreditRetryEntity> findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(
            LocalDateTime now, Limit limit);
}
