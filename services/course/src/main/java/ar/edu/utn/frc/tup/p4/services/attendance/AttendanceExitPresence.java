package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceMarkedBy;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** The attendance record of a student in an exit QR class. */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AttendanceExitPresence {

    /** Records persistence. */
    private final AttendanceRecordRepository recordRepository;

    /** Statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /**
     * Whether the student is present in the class.
     *
     * @param session the class
     * @param studentId student user identifier
     * @return true when the student has the PRESENT status
     */
    public boolean isPresent(ClassSession session, UUID studentId) {
        UUID presentId = presentStatusId(session);
        return recordRepository.findByClassSessionIdAndStudentId(session.getId(), studentId)
                .filter(record -> presentId.equals(record.getStatusId())).isPresent();
    }

    /**
     * Sets the student present. A student already present stays as is, and a student the
     * professor already gave another status keeps it.
     *
     * @param session the class
     * @param studentId student user identifier
     * @param professorId professor accountable for the mark
     */
    public void registerPresent(ClassSession session, UUID studentId, UUID professorId) {
        UUID presentId = presentStatusId(session);
        AttendanceRecord existing = recordRepository
                .findByClassSessionIdAndStudentId(session.getId(), studentId).orElse(null);
        if (existing != null) {
            if (!presentId.equals(existing.getStatusId())) {
                throw new AttendanceRuleException(HttpStatus.CONFLICT, "ATTENDANCE_ALREADY_SET",
                        "The student already has another status in this class; change it from the list");
            }
            return;
        }
        AttendanceRecord record = new AttendanceRecord();
        record.setClassSessionId(session.getId());
        record.setStudentId(studentId);
        record.setStatusId(presentId);
        record.setMethod(AttendanceMethod.QR_EXIT);
        record.setMarkedBy(AttendanceMarkedBy.PROFESSOR);
        record.markCreatedBy(professorId);
        recordRepository.saveAndFlush(record);
    }

    private UUID presentStatusId(ClassSession session) {
        return settingsService.load(session.getCourseCohortId()).statuses().stream()
                .filter(status -> AttendanceSettingsService.PRESENT_CODE.equals(status.getCode()))
                .findFirst().orElseThrow().getId();
    }
}
