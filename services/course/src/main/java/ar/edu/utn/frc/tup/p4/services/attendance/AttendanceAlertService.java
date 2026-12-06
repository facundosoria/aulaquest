package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertRule;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.NetworkZone;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceAlertRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.network.NetworkZoneClassifier;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Raises and reads the suspicion alerts of QR classes. Alerts are always stored, even when their
 * level is hidden in the settings; visibility is applied when they are read. Nothing here ever
 * rejects a student: signals are for the professor.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class AttendanceAlertService {

    /** Alerts persistence. */
    private final AttendanceAlertRepository alertRepository;

    /**
     * Creates the service.
     *
     * @param alerts alerts persistence
     */
    public AttendanceAlertService(AttendanceAlertRepository alerts) {
        this.alertRepository = alerts;
    }

    /**
     * An alert together with the level the cohort settings give to its type.
     *
     * @param alert the stored alert, never modified
     * @param level level to show, which may differ from the stored one
     */
    public record VisibleAlert(AttendanceAlert alert, AttendanceAlertLevel level) {
    }

    /**
     * Unresolved alerts split by what the settings allow to see.
     *
     * @param visible alerts of the visible types, after the optional filters
     * @param hiddenCount alerts hidden by the settings
     */
    public record VisibleAlerts(List<VisibleAlert> visible, int hiddenCount) {
    }

    /**
     * Evaluates the network rules of a confirmation and stores the alerts that apply.
     *
     * @param session class being confirmed
     * @param studentId student who confirms
     * @param claimIp address that scanned the QR, may be blank
     * @param confirmIp address that confirms, may be null
     * @return the alerts that were raised
     */
    public List<AttendanceAlert> raiseNetworkAlerts(ClassSession session, UUID studentId,
                                                    String claimIp, String confirmIp) {
        NetworkZone zone = NetworkZoneClassifier.classify(session.getTeacherIp(), confirmIp);
        List<AttendanceAlert> raised = new ArrayList<>();
        if (zone == NetworkZone.EXTERNAL) {
            raised.add(build(session, studentId, AttendanceAlertType.EXTERNAL_NETWORK,
                    AttendanceAlertLevel.LOW, zone));
        }
        boolean changed = claimIp != null && !claimIp.isBlank() && confirmIp != null
                && !NetworkZoneClassifier.sameNetwork(claimIp, confirmIp);
        if (changed) {
            raised.add(build(session, studentId, AttendanceAlertType.NETWORK_CHANGED,
                    AttendanceAlertLevel.MEDIUM, zone));
        }
        return alertRepository.saveAll(raised);
    }

    /**
     * Stores the device alerts a confirmation raised. The zone only says where the student was,
     * as for the network alerts; no address and no device id is kept.
     *
     * @param session class being confirmed
     * @param studentId student who confirms
     * @param confirmIp address that confirms, may be null
     * @param findings alerts decided by the device rules
     * @return the alerts that were raised
     */
    public List<AttendanceAlert> raiseDeviceAlerts(ClassSession session, UUID studentId, String confirmIp,
                                                   List<DeviceAlertRules.Finding> findings) {
        NetworkZone zone = NetworkZoneClassifier.classify(session.getTeacherIp(), confirmIp);
        List<AttendanceAlert> raised = new ArrayList<>();
        for (DeviceAlertRules.Finding finding : findings) {
            AttendanceAlert alert = build(session, studentId, finding.type(), finding.level(), zone);
            alert.setRelatedStudentId(finding.relatedStudentId());
            raised.add(alert);
        }
        return alertRepository.saveAll(raised);
    }

    /**
     * Finds an alert of a class.
     *
     * @param classId class identifier
     * @param alertId alert identifier
     * @return the alert, when it belongs to the class
     */
    public java.util.Optional<AttendanceAlert> find(UUID classId, UUID alertId) {
        return alertRepository.findById(alertId).filter(found -> found.getClassSessionId().equals(classId));
    }

    /**
     * Marks an alert as reviewed.
     *
     * @param alert the alert
     * @param userId professor who reviewed it
     */
    public void markResolved(AttendanceAlert alert, UUID userId) {
        alert.setResolved(true);
        alert.setResolvedBy(userId);
        alert.setResolvedAt(java.time.LocalDateTime.now());
        alert.markUpdatedBy(userId);
        alertRepository.save(alert);
    }

    /**
     * Reads the unresolved alerts of a class applying the visibility of the cohort settings.
     *
     * @param classId class identifier
     * @param settings cohort settings
     * @param level optional level filter
     * @param zone optional network filter
     * @return visible alerts and how many the settings hide
     */
    public VisibleAlerts readVisible(UUID classId, AttendanceSettings settings,
                                     AttendanceAlertLevel level, NetworkZone zone) {
        List<AttendanceAlert> all =
                alertRepository.findByClassSessionIdAndResolvedFalseOrderByCreatedDatetimeAsc(classId);
        List<VisibleAlert> visible = new ArrayList<>();
        int hidden = 0;
        for (AttendanceAlert alert : all) {
            // The cohort decides the level and the visibility of each type, also for alerts already raised.
            // The stored alert is not touched: the level to show travels next to it.
            AttendanceAlertRule rule = settings.getAlertRules().get(alert.getType());
            AttendanceAlertLevel effective = rule == null ? alert.getLevel() : rule.getLevel();
            if (rule != null && !rule.isVisible()) {
                hidden++;
            } else if ((level == null || effective == level)
                    && (zone == null || alert.getNetworkZone() == zone)) {
                visible.add(new VisibleAlert(alert, effective));
            }
        }
        return new VisibleAlerts(visible, hidden);
    }

    private AttendanceAlert build(ClassSession session, UUID studentId, AttendanceAlertType type,
                                  AttendanceAlertLevel level, NetworkZone zone) {
        AttendanceAlert alert = new AttendanceAlert();
        alert.setClassSessionId(session.getId());
        alert.setStudentId(studentId);
        alert.setType(type);
        alert.setLevel(level);
        alert.setNetworkZone(zone);
        alert.markCreatedBy(studentId);
        return alert;
    }
}
