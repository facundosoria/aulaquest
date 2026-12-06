package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrAutoCloseService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Looks, at a fixed delay, for QR classes that stayed open longer than the
 * maximum and closes them. It is the guarantee behind the professor's screen,
 * which closes the class when it is left but cannot when the tab is shut or the
 * connection drops. Requires @EnableScheduling.
 */
@Component
public class AttendanceQrAutoCloseJob {

    /** Records the classes closed and a run that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(AttendanceQrAutoCloseJob.class);

    /** Closes the classes. */
    private final AttendanceQrAutoCloseService autoCloseService;

    /** Minutes a QR class may stay open. */
    private final long maxOpenMinutes;

    /**
     * Creates the job.
     *
     * @param service closes the classes
     * @param maxOpen minutes a QR class may stay open
     */
    public AttendanceQrAutoCloseJob(AttendanceQrAutoCloseService service,
                                    @Value("${app.attendance.qr-max-open-minutes:240}") long maxOpen) {
        this.autoCloseService = service;
        this.maxOpenMinutes = maxOpen;
    }

    /** Runs one pass; a failure is logged so the next pass still happens. */
    @Scheduled(fixedDelayString = "${app.attendance.qr-auto-close-interval-ms:300000}",
            initialDelayString = "${app.attendance.qr-auto-close-interval-ms:300000}")
    public void run() {
        try {
            int closed = autoCloseService.closeOpenedBefore(LocalDateTime.now().minusMinutes(maxOpenMinutes));
            if (closed > 0) {
                LOG.info("Closed {} QR classes left open for more than {} minutes", closed, maxOpenMinutes);
            }
        } catch (RuntimeException exception) {
            LOG.error("The QR auto-close job failed; it will run again", exception);
        }
    }
}
