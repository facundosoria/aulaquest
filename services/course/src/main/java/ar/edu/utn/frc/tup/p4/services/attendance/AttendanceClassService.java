package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMarkedBy;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Classes of a Course Cohort and the attendance records taken in them. */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttendanceClassService {

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Records persistence. */
    private final AttendanceRecordRepository recordRepository;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Settings and statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Attendance roster of the cohort. */
    private final AttendanceRosterService rosterService;

    /** Gives QR classes their secret and network baseline. */
    private final QrClassInitializer qrInitializer;

    /** Tells today in the time zone of the institution. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param records records persistence
     * @param access authorization of the module
     * @param settings settings and statuses service
     * @param roster roster service
     * @param qr prepares QR classes
     * @param attendanceClock clock of the institution
     */
    public AttendanceClassService(ClassSessionRepository classes,
                                  AttendanceRecordRepository records,
                                  AttendanceAccessService access,
                                  AttendanceSettingsService settings,
                                  AttendanceRosterService roster,
                                  QrClassInitializer qr,
                                  Clock attendanceClock) {
        this.classRepository = classes;
        this.recordRepository = records;
        this.accessService = access;
        this.settingsService = settings;
        this.rosterService = roster;
        this.qrInitializer = qr;
        this.clock = attendanceClock;
    }

    /**
     * A student of the roster with the status they got in a class.
     *
     * @param student the student
     * @param statusId present or absent status in the class, null when never saved (absent)
     * @param tagIds complementary statuses of the mark
     * @param observation note of the professor, null when none
     */
    public record MarkedStudent(RosterStudent student, UUID statusId, Set<UUID> tagIds, String observation) {
    }

    /**
     * A class together with its roster.
     *
     * @param session the class
     * @param students roster students with their current status
     */
    public record ClassDetail(ClassSession session, List<MarkedStudent> students) {
    }

    /**
     * A mark to save.
     *
     * @param studentId user identifier of the student
     * @param statusId present or absent status to give
     * @param tagIds complementary statuses, null for none
     * @param observation note about the attendance, null or blank for none
     */
    public record RecordInput(UUID studentId, UUID statusId, Set<UUID> tagIds, String observation) {
    }

    /**
     * A validated mark waiting to be stored.
     *
     * @param statusId present or absent status to give
     * @param tagIds complementary statuses
     * @param observation note about the attendance, null for none
     */
    private record Mark(UUID statusId, Set<UUID> tagIds, String observation) {
    }

    /**
     * Creates a new class; it never reuses an existing one.
     *
     * @param courseCohortId Course Cohort identifier
     * @param classDate date of the class, today when null
     * @param method how attendance is taken
     * @param label optional label
     * @return the created class
     */
    @Transactional
    public ClassSession create(UUID courseCohortId, LocalDate classDate, AttendanceMethod method, String label) {
        accessService.requireWrite(courseCohortId);
        LocalDate today = LocalDate.now(clock);
        LocalDate date = classDate == null ? today : classDate;
        if (date.isAfter(today)) {
            throw rule(HttpStatus.BAD_REQUEST, "FUTURE_CLASS_DATE", "The class date cannot be in the future");
        }
        String cleanLabel = label == null || label.isBlank() ? null : label.trim();
        if (cleanLabel != null && cleanLabel.length() > ClassSession.MAX_LABEL_LENGTH) {
            throw rule(HttpStatus.BAD_REQUEST, "LABEL_TOO_LONG",
                    "The label has at most " + ClassSession.MAX_LABEL_LENGTH + " characters");
        }

        // The live view only reads, so the cohort defaults must exist before the first poll.
        settingsService.load(courseCohortId);
        UUID userId = accessService.currentUserId();
        ClassSession session = new ClassSession();
        session.setCourseCohortId(courseCohortId);
        session.setClassDate(date);
        session.setLabel(cleanLabel);
        session.setMethod(method);
        session.setStatus(AttendanceClassStatus.OPEN);
        session.setOpenedBy(userId);
        session.markCreatedBy(userId);
        if (method == AttendanceMethod.QR) {
            qrInitializer.prepare(session);
        }
        return classRepository.save(session);
    }

    /**
     * Lists the classes of a cohort, optionally those of one day.
     *
     * @param courseCohortId Course Cohort identifier
     * @param date day to narrow the list to, or null for every class
     * @return the classes
     */
    @Transactional(readOnly = true)
    public List<ClassSession> list(UUID courseCohortId, LocalDate date) {
        accessService.requireRead(courseCohortId);
        return date == null
                ? classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(courseCohortId)
                : classRepository.findByCourseCohortIdAndClassDateOrderByCreatedDatetimeAsc(courseCohortId, date);
    }

    /**
     * Lists the classes of a cohort, optionally those of one day, with pagination.
     *
     * @param courseCohortId Course Cohort identifier
     * @param date day to narrow the list to, or null for every class
     * @param pageable pagination parameters
     * @return page of classes
     */
    @Transactional(readOnly = true)
    public Page<ClassSession> list(UUID courseCohortId, LocalDate date, Pageable pageable) {
        accessService.requireRead(courseCohortId);
        return date == null
                ? classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(courseCohortId, pageable)
                : classRepository.findByCourseCohortIdAndClassDateOrderByCreatedDatetimeAsc(courseCohortId, date, pageable);
    }

    /**
     * Reads a class with every roster student and their status.
     *
     * @param classId class identifier
     * @return the class and its roster
     */
    @Transactional(readOnly = true)
    public ClassDetail getDetail(UUID classId) {
        return detailOf(accessService.loadForRead(classId));
    }

    /**
     * Saves marks in bulk, overwriting the previous status of each student.
     *
     * @param classId class identifier
     * @param inputs marks to save
     * @return the class and its roster after the save
     */
    @Transactional
    public ClassDetail saveRecords(UUID classId, List<RecordInput> inputs) {
        ClassSession session = accessService.loadForWrite(classId);
        UUID cohortId = session.getCourseCohortId();
        List<RosterStudent> roster = rosterService.findRoster(cohortId);
        Set<UUID> rosterIds = roster.stream().map(RosterStudent::studentId).collect(Collectors.toSet());
        Map<UUID, AttendanceStatus> statuses = settingsService.load(cohortId).statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, status -> status));

        // The last mark of a student wins when the request repeats one.
        Map<UUID, Mark> wanted = new HashMap<>();
        for (RecordInput input : inputs) {
            wanted.put(input.studentId(), validMark(input, rosterIds, statuses));
        }

        UUID userId = accessService.currentUserId();
        Map<UUID, AttendanceRecord> existing = recordRepository.findByClassSessionId(classId).stream()
                .collect(Collectors.toMap(AttendanceRecord::getStudentId, record -> record));
        for (Map.Entry<UUID, Mark> mark : wanted.entrySet()) {
            upsert(session, existing.get(mark.getKey()), mark.getKey(), mark.getValue(), userId);
        }
        settingsService.requestAbsenceAlertCheck(cohortId);
        return detailOf(session, roster);
    }

    /**
     * Checks one mark of the request against the roster and the statuses of the cohort.
     *
     * @param input mark of the request
     * @param rosterIds students of the attendance roster
     * @param statuses statuses of the cohort by id
     * @return the mark, ready to be stored
     */
    private Mark validMark(RecordInput input, Set<UUID> rosterIds, Map<UUID, AttendanceStatus> statuses) {
        if (!rosterIds.contains(input.studentId())) {
            throw rule(HttpStatus.BAD_REQUEST, "STUDENT_NOT_IN_ROSTER",
                    "The student is not part of the attendance roster");
        }
        AttendanceStatus status = statuses.get(input.statusId());
        if (status == null || !status.isActive() || !status.isSystemDefined()) {
            throw rule(HttpStatus.BAD_REQUEST, "STATUS_NOT_AVAILABLE",
                    "The mark must be the present or the absent status");
        }
        Set<UUID> requested = input.tagIds() == null ? Set.of() : input.tagIds();
        // An empty (null) tag is not in the map either, so it is rejected like an unknown one.
        for (UUID tagId : requested) {
            AttendanceStatus tag = statuses.get(tagId);
            if (tag == null || !tag.isActive() || tag.isSystemDefined()) {
                throw rule(HttpStatus.BAD_REQUEST, "TAG_NOT_AVAILABLE",
                        "The tag does not exist, is not active or is not a complementary status");
            }
        }
        return new Mark(input.statusId(), Set.copyOf(requested), cleanObservation(input.observation()));
    }

    private String cleanObservation(String observation) {
        if (observation == null || observation.isBlank()) {
            return null;
        }
        String clean = observation.trim();
        if (clean.length() > AttendanceRecord.MAX_OBSERVATION_LENGTH) {
            throw rule(HttpStatus.BAD_REQUEST, "OBSERVATION_TOO_LONG",
                    "The observation has at most " + AttendanceRecord.MAX_OBSERVATION_LENGTH + " characters");
        }
        return clean;
    }

    private void upsert(ClassSession session, AttendanceRecord current, UUID studentId, Mark mark,
                        UUID userId) {
        AttendanceRecord record = current;
        if (record == null) {
            record = new AttendanceRecord();
            record.setClassSessionId(session.getId());
            record.setStudentId(studentId);
            record.markCreatedBy(userId);
        } else if (record.getStatusId().equals(mark.statusId()) && record.getTagIds().equals(mark.tagIds())
                && Objects.equals(record.getObservation(), mark.observation())) {
            return;
        }
        record.setStatusId(mark.statusId());
        record.getTagIds().clear();
        record.getTagIds().addAll(mark.tagIds());
        record.setObservation(mark.observation());
        record.setMethod(session.getMethod());
        record.setMarkedBy(AttendanceMarkedBy.PROFESSOR);
        record.markUpdatedBy(userId);
        recordRepository.save(record);
    }

    private ClassDetail detailOf(ClassSession session) {
        return detailOf(session, rosterService.findRoster(session.getCourseCohortId()));
    }

    private ClassDetail detailOf(ClassSession session, List<RosterStudent> roster) {
        Map<UUID, AttendanceRecord> recordByStudent = recordRepository.findByClassSessionId(session.getId())
                .stream().collect(Collectors.toMap(AttendanceRecord::getStudentId, record -> record));
        List<MarkedStudent> students = roster.stream()
                .map(student -> markedOf(student, recordByStudent.get(student.studentId())))
                .toList();
        return new ClassDetail(session, students);
    }

    private MarkedStudent markedOf(RosterStudent student, AttendanceRecord record) {
        return record == null
                ? new MarkedStudent(student, null, Set.of(), null)
                : new MarkedStudent(student, record.getStatusId(), new HashSet<>(record.getTagIds()),
                        record.getObservation());
    }

    private AttendanceRuleException rule(HttpStatus status, String code, String message) {
        return new AttendanceRuleException(status, code, message);
    }
}
