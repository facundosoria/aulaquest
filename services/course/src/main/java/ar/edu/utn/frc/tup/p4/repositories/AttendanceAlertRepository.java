package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Persistence of the suspicion alerts of QR classes. */
@Repository
public interface AttendanceAlertRepository extends JpaRepository<AttendanceAlert, UUID> {

    /**
     * Lists the alerts of a class that nobody reviewed yet, oldest first.
     *
     * @param classSessionId class identifier
     * @return the unresolved alerts
     */
    List<AttendanceAlert> findByClassSessionIdAndResolvedFalseOrderByCreatedDatetimeAsc(UUID classSessionId);
}
