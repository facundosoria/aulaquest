package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAbsenceAlertState;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.StudentAbsenceAlert;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceAbsenceAlertStateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationRequests;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Finds the students of an active cohort that just reached the absence threshold and hands one
 * alert per student to {@link StudentAbsenceAlertDispatcher}. A student is alerted when they
 * enter the alert, not while they stay in it; leaving it re-arms the alert.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AbsenceAlertEvaluator {

    /** Frontend route of a course. */
    private static final String COURSE_PATH = "/courses/";

    /** Cohorts persistence, locked to serialize the checks of one cohort. */
    private final CourseCohortRepository cohortRepository;

    /** Single definition of who is flagged. */
    private final AttendanceHistoryService historyService;

    /** Settings of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Stored alert state of the students. */
    private final AttendanceAbsenceAlertStateRepository stateRepository;

    /** Carries each alert to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the evaluator.
     *
     * @param cohorts cohorts persistence
     * @param history attendance history, source of the flag
     * @param settings settings of the cohort
     * @param states stored alert state
     * @param events Spring application event publisher
     */
    public AbsenceAlertEvaluator(CourseCohortRepository cohorts,
                                 AttendanceHistoryService history,
                                 AttendanceSettingsService settings,
                                 AttendanceAbsenceAlertStateRepository states,
                                 ApplicationEventPublisher events) {
        this.cohortRepository = cohorts;
        this.historyService = history;
        this.settingsService = settings;
        this.stateRepository = states;
        this.applicationEvents = events;
    }

    /**
     * Checks every student of the roster and alerts the ones that entered the alert. It does
     * nothing for a cohort that is not active. It runs in its own transaction, apart from the
     * change that asked for it.
     *
     * @param courseCohortId Course Cohort identifier
     * @return how many alerts were raised
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int evaluate(UUID courseCohortId) {
        // The lock serializes concurrent checks, so two quick saves cannot alert the same student twice.
        Optional<CourseCohort> locked = cohortRepository.findByIdAndActiveTrueForUpdate(courseCohortId);
        if (locked.isEmpty() || locked.get().getStatus() != CohortStatus.ACTIVE) {
            return 0;
        }
        String courseName = InvitationRequests.courseName(locked.get());
        AttendanceSettings settings = settingsService.load(courseCohortId).settings();
        Map<UUID, AttendanceAbsenceAlertState> states = stateRepository.findByCourseCohortId(courseCohortId)
                .stream().collect(Collectors.toMap(AttendanceAbsenceAlertState::getStudentId, Function.identity()));

        int raised = 0;
        for (StudentHistory row : historyService.loadClosedHistory(courseCohortId).students()) {
            UUID studentId = row.student().studentId();
            AttendanceAbsenceAlertState state = states.get(studentId);
            boolean wasFlagged = state != null && state.isFlagged();
            boolean flagged = row.metrics().flagged();
            if (flagged && !wasFlagged) {
                store(courseCohortId, studentId, state, true);
                applicationEvents.publishEvent(alertOf(courseCohortId, courseName, settings, row));
                raised++;
            } else if (!flagged && wasFlagged) {
                store(courseCohortId, studentId, state, false);
            }
        }
        return raised;
    }

    private void store(UUID courseCohortId, UUID studentId, AttendanceAbsenceAlertState current, boolean flagged) {
        AttendanceAbsenceAlertState state = current;
        if (state == null) {
            state = new AttendanceAbsenceAlertState();
            state.setCourseCohortId(courseCohortId);
            state.setStudentId(studentId);
        }
        state.setFlagged(flagged);
        if (flagged) {
            state.setNotifiedAt(LocalDateTime.now());
        }
        stateRepository.save(state);
    }

    private StudentAbsenceAlert alertOf(UUID courseCohortId, String courseName, AttendanceSettings settings,
                                        StudentHistory row) {
        AbsenceThresholdType type = settings.getAbsenceThresholdType();
        int thresholdValue = type == AbsenceThresholdType.COUNT
                ? settings.getAbsenceThresholdCount()
                : settings.getAbsenceThresholdPercent();
        return new StudentAbsenceAlert(
                row.student().studentId(),
                courseCohortId,
                courseName,
                row.metrics().absences().setScale(0, RoundingMode.HALF_UP).intValue(),
                type.name(),
                thresholdValue,
                COURSE_PATH + courseCohortId);
    }
}
