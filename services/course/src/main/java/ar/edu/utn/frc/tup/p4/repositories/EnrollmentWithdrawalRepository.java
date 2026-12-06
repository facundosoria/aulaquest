package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EnrollmentWithdrawal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Spring Data repository for the Enrollment withdrawal records. */
@Repository
public interface EnrollmentWithdrawalRepository extends JpaRepository<EnrollmentWithdrawal, UUID> {

    /**
     * Lists the withdrawals of an Enrollment, oldest first.
     *
     * @param enrollmentId Enrollment identifier
     * @return the withdrawal records of the Enrollment
     */
    List<EnrollmentWithdrawal> findByEnrollmentIdOrderByWithdrawalDatetimeAsc(UUID enrollmentId);
}
