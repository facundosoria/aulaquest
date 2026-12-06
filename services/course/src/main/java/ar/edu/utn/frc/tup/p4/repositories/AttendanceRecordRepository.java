package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of the attendance records. */
@Repository
public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, UUID> {

    /**
     * Lists the records of one class.
     *
     * @param classSessionId class identifier
     * @return the records of the class
     */
    List<AttendanceRecord> findByClassSessionId(UUID classSessionId);

    /**
     * Lists the records of several classes.
     *
     * @param classSessionIds class identifiers
     * @return the records of those classes
     */
    List<AttendanceRecord> findByClassSessionIdIn(Collection<UUID> classSessionIds);

    /**
     * Finds the records of one student in a set of classes.
     *
     * @param classSessionIds class identifiers
     * @param studentId student user identifier
     * @return the records of that student in those classes
     */
    List<AttendanceRecord> findByClassSessionIdInAndStudentId(Collection<UUID> classSessionIds, UUID studentId);

    /**
     * Tells whether any record uses a status.
     *
     * @param statusId status identifier
     * @return true when at least one record uses it
     */
    boolean existsByStatusId(UUID statusId);

    /**
     * Tells whether any record carries a status as a complementary tag.
     *
     * @param statusId status identifier
     * @return true when at least one record is tagged with it
     */
    @Query("SELECT COUNT(r) > 0 FROM AttendanceRecord r JOIN r.tagIds t WHERE t = :statusId")
    boolean existsByTag(@Param("statusId") UUID statusId);

    /**
     * Removes a status from every record that carries it as a complementary tag.
     *
     * @param statusId status identifier
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM attendance_record_tag WHERE status_id = :statusId", nativeQuery = true)
    void removeTag(@Param("statusId") UUID statusId);

    /**
     * Finds the record of one student in one class.
     *
     * @param classSessionId class identifier
     * @param studentId student user identifier
     * @return the record, when the student is marked
     */
    Optional<AttendanceRecord> findByClassSessionIdAndStudentId(UUID classSessionId, UUID studentId);

    /**
     * Tells whether a QR ticket already registered a student in a class.
     *
     * @param classSessionId class identifier
     * @param ticketNonce nonce of the ticket
     * @return true when the ticket was used
     */
    boolean existsByClassSessionIdAndTicketNonce(UUID classSessionId, String ticketNonce);
}
