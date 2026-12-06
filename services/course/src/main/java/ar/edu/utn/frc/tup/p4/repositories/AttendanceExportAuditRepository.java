package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExportAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/** Persistence of the attendance export audit trail. */
@Repository
public interface AttendanceExportAuditRepository extends JpaRepository<AttendanceExportAudit, UUID> {
}
