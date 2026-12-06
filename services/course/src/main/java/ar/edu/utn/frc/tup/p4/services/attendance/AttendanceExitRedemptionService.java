package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExitPass;
import ar.edu.utn.frc.tup.p4.entities.AttendanceExitScanner;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExitPassRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitScannerService.ScannerContext;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceExitStudentDirectory.StudentCard;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * What an enabled phone does at the door: show who owns a scanned pass, with name and
 * photo so the professor can compare them with the person, and set that student present.
 * The phone has no session, so the gateway sends no organization: each scan runs in the
 * organization of the class the phone was enabled for.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AttendanceExitRedemptionService {

    /** Enabled phones. */
    private final AttendanceExitScannerService scannerService;

    /** Passes persistence. */
    private final AttendanceExitPassRepository passRepository;

    /** Tells whether the student still belongs to the cohort. */
    private final AttendanceAccessService accessService;

    /** Reads and writes the attendance record. */
    private final AttendanceExitPresence presence;

    /** Name, student number and photo of the student. */
    private final AttendanceExitStudentDirectory directory;

    /** Tells the organization of the class, which the phone does not send. */
    private final CourseCohortRepository cohortRepository;

    /** Keeps the record and the pass in one short write. */
    private final TransactionTemplate transactions;

    /** Tells the current instant. */
    private final Clock clock;

    /**
     * Student a pass belongs to.
     *
     * @param card name, student number and photo
     * @param registered whether the student is present in the class
     */
    public record PassOwner(StudentCard card, boolean registered) {
    }

    /**
     * Tells who owns a scanned pass, without registering anything.
     *
     * @param credential credential of the phone
     * @param token value read from the QR of the student
     * @return the owner and whether they are already present
     */
    public PassOwner inspect(String credential, String token) {
        ScannerContext context = scannerService.resolve(credential);
        ClassSession session = context.session();
        return inOrganizationOf(session, () -> {
            AttendanceExitPass pass = findPass(session, token);
            return owner(session, pass, presence.isPresent(session, pass.getStudentId()));
        });
    }

    /**
     * Sets the owner of a scanned pass present. Scanning the same pass again changes nothing.
     *
     * @param credential credential of the phone
     * @param token value read from the QR of the student
     * @return the owner, always registered
     */
    public PassOwner redeem(String credential, String token) {
        ScannerContext context = scannerService.resolve(credential);
        return inOrganizationOf(context.session(), () -> register(context, token));
    }

    private PassOwner register(ScannerContext context, String token) {
        ClassSession session = context.session();
        AttendanceExitRules.requireOpen(session);
        AttendanceExitPass pass = findPass(session, token);
        accessService.requireEnabledStudent(session.getCourseCohortId(), pass.getStudentId());
        AttendanceExitScanner scanner = context.scanner();
        try {
            transactions.executeWithoutResult(status -> {
                presence.registerPresent(session, pass.getStudentId(), scanner.getCreatedUser());
                pass.redeem(scanner, LocalDateTime.now(clock));
                passRepository.save(pass);
                scannerService.markUsed(scanner);
            });
        } catch (DataIntegrityViolationException duplicate) {
            // The same pass was scanned twice at once: the other scan registered the student.
            if (!presence.isPresent(session, pass.getStudentId())) {
                throw duplicate;
            }
        }
        return owner(session, pass, true);
    }

    /**
     * Runs a scan in the organization of the class. It comes from the database, through the
     * credential of the phone, so it is as trusted as the organization of an event. The
     * organization lives on the lazily loaded Course Base, so it is read inside a transaction.
     *
     * @param <T> result of the scan
     * @param session class of the phone
     * @param work what the scan does
     * @return what the scan returned
     */
    private <T> T inOrganizationOf(ClassSession session, Supplier<T> work) {
        UUID organizationId = transactions.execute(status ->
                        cohortRepository.findUnscopedById(session.getCourseCohortId())
                                .map(CourseCohort::getOrganizationId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Class not found"));
        AtomicReference<T> result = new AtomicReference<>();
        OrganizationScope.withEventOrganization(organizationId, () -> result.set(work.get()));
        return result.get();
    }

    private AttendanceExitPass findPass(ClassSession session, String token) {
        return passRepository.findByToken(token)
                .filter(pass -> pass.getClassSessionId().equals(session.getId()))
                .orElseThrow(() -> new AttendanceRuleException(HttpStatus.NOT_FOUND, "PASS_NOT_FOUND",
                        "This pass does not belong to this class"));
    }

    private PassOwner owner(ClassSession session, AttendanceExitPass pass, boolean registered) {
        UUID studentId = pass.getStudentId();
        return new PassOwner(directory.find(session.getCourseCohortId(), studentId), registered);
    }
}
