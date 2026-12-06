package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitPass;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of the exit passes. */
@Repository
public interface AttendanceExitPassRepository extends JpaRepository<AttendanceExitPass, UUID> {

    /**
     * Lists the passes of one class.
     *
     * @param classSessionId class identifier
     * @return the passes issued in the class
     */
    List<AttendanceExitPass> findByClassSessionId(UUID classSessionId);

    /**
     * Pass of one student in one class.
     *
     * @param classSessionId class identifier
     * @param studentId student user identifier
     * @return the pass, if the student already got one
     */
    Optional<AttendanceExitPass> findByClassSessionIdAndStudentId(UUID classSessionId, UUID studentId);

    /**
     * Pass carried by a scanned QR.
     *
     * @param token value in the QR
     * @return the pass, if any
     */
    Optional<AttendanceExitPass> findByToken(String token);
}
