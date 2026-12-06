package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitPass;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitPassRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * The student side of an exit QR class: a logged-in student of the cohort gets a
 * personal pass to show at the door. The pass registers nothing by itself.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AttendanceExitPassService {

    /** Random bytes in a pass token: 128 bits, written as 32 hexadecimal characters. */
    private static final int TOKEN_BYTES = 16;

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Passes persistence. */
    private final AttendanceExitPassRepository passRepository;

    /** Tells whether the student belongs to the cohort. */
    private final AttendanceAccessService accessService;

    /** Tells whether the student is already present. */
    private final AttendanceExitPresence presence;

    /** Keeps the insert of a pass apart, so a concurrent duplicate can be read back. */
    private final TransactionTemplate transactions;

    /**
     * Exit pass of a student.
     *
     * @param session the class
     * @param token value the phone shows as a QR
     * @param registered whether the student is already present in the class
     */
    public record StudentPass(ClassSession session, String token, boolean registered) {
    }

    /**
     * Gives the student their pass, creating it on the first call while the class is open.
     * Asking again returns the same pass.
     *
     * @param classId exit class
     * @param studentId authenticated student
     * @return the pass of the student
     */
    public StudentPass issue(UUID classId, UUID studentId) {
        ClassSession session = loadForStudent(classId, studentId);
        AttendanceExitPass pass = passRepository.findByClassSessionIdAndStudentId(classId, studentId)
                .orElse(null);
        if (pass == null) {
            AttendanceExitRules.requireOpen(session);
            pass = create(session, studentId);
        }
        return new StudentPass(session, pass.getToken(), presence.isPresent(session, studentId));
    }

    /**
     * The pass the student already has, to follow whether it was scanned.
     *
     * @param classId exit class
     * @param studentId authenticated student
     * @return the pass of the student
     */
    public StudentPass current(UUID classId, UUID studentId) {
        ClassSession session = loadForStudent(classId, studentId);
        AttendanceExitPass pass = passRepository.findByClassSessionIdAndStudentId(classId, studentId)
                .orElseThrow(() -> new AttendanceRuleException(HttpStatus.NOT_FOUND, "PASS_NOT_FOUND",
                        "You do not have an exit pass for this class yet"));
        return new StudentPass(session, pass.getToken(), presence.isPresent(session, studentId));
    }

    private ClassSession loadForStudent(UUID classId, UUID studentId) {
        ClassSession session = classRepository.findById(classId)
                .filter(ClassSession::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found"));
        AttendanceExitRules.requireExitClass(session);
        accessService.requireEnabledStudent(session.getCourseCohortId(), studentId);
        return session;
    }

    private AttendanceExitPass create(ClassSession session, UUID studentId) {
        try {
            return transactions.execute(status -> {
                AttendanceExitPass pass = new AttendanceExitPass();
                pass.setClassSessionId(session.getId());
                pass.setStudentId(studentId);
                pass.setToken(AttendanceExitRules.randomHex(TOKEN_BYTES));
                pass.markCreatedBy(studentId);
                return passRepository.saveAndFlush(pass);
            });
        } catch (DataIntegrityViolationException duplicate) {
            // The same student asked twice at once: the other request created the pass.
            return passRepository.findByClassSessionIdAndStudentId(session.getId(), studentId)
                    .orElseThrow(() -> duplicate);
        }
    }
}
