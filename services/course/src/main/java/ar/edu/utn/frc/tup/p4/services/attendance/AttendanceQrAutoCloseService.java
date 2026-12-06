package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Closes the QR classes nobody closed. A QR class does not count in the metrics while it is open,
 * so one left open (the professor reloaded, shut the tab or lost the connection) would hide its
 * absences for good.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceQrAutoCloseService {

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Asks for the absence alerts to be checked once a class starts to count. */
    private final AttendanceSettingsService settingsService;

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param settings settings and statuses service
     */
    public AttendanceQrAutoCloseService(ClassSessionRepository classes, AttendanceSettingsService settings) {
        this.classRepository = classes;
        this.settingsService = settings;
    }

    /**
     * Closes the open QR classes that were opened, or last reopened, before a moment.
     *
     * @param openedBefore classes last changed before this moment are closed
     * @return how many classes were closed
     */
    @Transactional
    public int closeOpenedBefore(LocalDateTime openedBefore) {
        List<ClassSession> stale = new ArrayList<>();
        // Exit classes gather marks while open too, so they are closed the same way.
        for (AttendanceMethod method : List.of(AttendanceMethod.QR, AttendanceMethod.QR_EXIT)) {
            stale.addAll(classRepository.findByMethodAndStatusAndLastUpdatedDatetimeBefore(
                    method, AttendanceClassStatus.OPEN, openedBefore));
        }
        for (ClassSession session : stale) {
            session.setStatus(AttendanceClassStatus.CLOSED);
            // No person closed it: the empty author tells the history it was the system.
            session.markUpdatedBy(null);
        }
        classRepository.saveAll(stale);
        // Every closed class starts to count, so its students without a mark gain an absence.
        stale.stream().map(ClassSession::getCourseCohortId).distinct()
                .forEach(settingsService::requestAbsenceAlertCheck);
        return stale.size();
    }
}
