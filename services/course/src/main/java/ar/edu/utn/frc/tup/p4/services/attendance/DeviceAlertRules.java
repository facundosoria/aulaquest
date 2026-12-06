package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Turns the device signals of users-service into suspicion alerts (the device rows of the alert
 * table of the attendance spec). Pure rules: nothing here reads or writes anything, and nothing
 * here can reject a student.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class DeviceAlertRules {

    /**
     * How recent a session must be to count as "just created". Zero turns the incognito rule off,
     * because no session is younger than nothing.
     */
    private final Duration recentSession;

    /**
     * Creates the rules.
     *
     * @param recentSessionMinutes minutes a session counts as recent for the incognito rule
     */
    public DeviceAlertRules(@Value("${attendance.alerts.recent-session-minutes:5}") long recentSessionMinutes) {
        this.recentSession = Duration.ofMinutes(recentSessionMinutes);
    }

    /**
     * An alert the rules decided to raise.
     *
     * @param type kind of alert
     * @param level severity of the alert
     * @param relatedStudentId the other student involved, or null
     */
    public record Finding(AttendanceAlertType type, AttendanceAlertLevel level, UUID relatedStudentId) {
    }

    /**
     * Decides which alerts a confirmation raises.
     *
     * @param signals what users-service knows about the device and the session
     * @param deviceProvided whether the browser sent its device id with the confirmation
     * @param usedByOtherCohortStudent whether another student of this cohort logged in from the device
     * @param now the instant of the confirmation
     * @return the alerts to raise, possibly none
     */
    public List<Finding> evaluate(DeviceSignalsResponseDto signals, boolean deviceProvided,
                                  boolean usedByOtherCohortStudent, Instant now) {
        List<Finding> findings = new ArrayList<>();

        // HIGH: the device already confirmed another student of this very class.
        for (UUID other : signals.deviceSharedInClassWith()) {
            findings.add(new Finding(AttendanceAlertType.SHARED_DEVICE, AttendanceAlertLevel.HIGH, other));
        }
        // HIGH: another student of the cohort used the device and this student never did. It is not
        // raised on top of a shared device: that one already says the same thing, and says who.
        if (findings.isEmpty() && deviceProvided && !signals.deviceKnownForStudent() && usedByOtherCohortStudent) {
            findings.add(new Finding(AttendanceAlertType.OTHER_STUDENT_DEVICE, AttendanceAlertLevel.HIGH, null));
        }
        // MEDIUM: the server knew nothing about the student before this login, and it was just now.
        if (signals.knownDevicesCount() == 0 && !signals.deviceKnownForStudent() && isRecent(signals, now)) {
            findings.add(new Finding(AttendanceAlertType.POSSIBLE_INCOGNITO, AttendanceAlertLevel.MEDIUM, null));
        }
        // MEDIUM: the student had devices and this is not one of them. With no device there is
        // nothing to compare, and the very first device of a student never raises it.
        if (deviceProvided && signals.knownDevicesCount() > 0 && !signals.deviceKnownForStudent()) {
            findings.add(new Finding(AttendanceAlertType.NEW_DEVICE, AttendanceAlertLevel.MEDIUM, null));
        }
        return findings;
    }

    private boolean isRecent(DeviceSignalsResponseDto signals, Instant now) {
        Instant startedAt = signals.sessionStartedAt();
        // The session start comes from the session, never from the JWT iat: a refresh renews iat.
        return startedAt != null && Duration.between(startedAt, now).compareTo(recentSession) < 0;
    }
}
