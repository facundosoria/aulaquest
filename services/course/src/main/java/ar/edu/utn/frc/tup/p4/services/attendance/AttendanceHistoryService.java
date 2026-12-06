package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStudentNote;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceStudentNoteRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.StudentMetrics;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.Threshold;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the students by classes matrix and the absence alerts. Every metric
 * comes from {@link AttendanceMetrics}, so the future export reuses this query.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceHistoryService {

    /** Decimals kept in the average percentage. */
    private static final int PERCENT_SCALE = 2;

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

    /** Metric formulas. */
    private final AttendanceMetrics metrics;

    /** General notes about the absences of the students. */
    private final AttendanceStudentNoteRepository noteRepository;

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param records records persistence
     * @param access authorization of the module
     * @param settings settings and statuses service
     * @param roster roster service
     * @param attendanceMetrics metric formulas
     * @param notes general notes about the absences of the students
     */
    public AttendanceHistoryService(ClassSessionRepository classes,
                                    AttendanceRecordRepository records,
                                    AttendanceAccessService access,
                                    AttendanceSettingsService settings,
                                    AttendanceRosterService roster,
                                    AttendanceMetrics attendanceMetrics,
                                    AttendanceStudentNoteRepository notes) {
        this.classRepository = classes;
        this.recordRepository = records;
        this.accessService = access;
        this.settingsService = settings;
        this.rosterService = roster;
        this.metrics = attendanceMetrics;
        this.noteRepository = notes;
    }

    /**
     * Row of the matrix: one student with the metrics.
     *
     * @param student the student
     * @param statusByClass present or absent status id per class id; classes without entry count as absent
     * @param tagsByClass complementary status ids per class id
     * @param observationByClass note per class id
     * @param metrics absences, percent and flag
     * @param observation general note about the absences of the student, null when none
     */
    public record StudentHistory(RosterStudent student, Map<UUID, UUID> statusByClass,
                                 Map<UUID, Set<UUID>> tagsByClass, Map<UUID, String> observationByClass,
                                 StudentMetrics metrics, String observation) {
    }

    /**
     * Whole history of a cohort.
     *
     * @param classes every class, oldest first
     * @param students one row per roster student
     * @param classesGiven classes counted in the metrics
     * @param averageAttendancePercent mean attendance of the roster, null without data
     * @param flaggedCount students that reached the absence threshold
     */
    public record History(List<ClassSession> classes, List<StudentHistory> students, int classesGiven,
                          BigDecimal averageAttendancePercent, int flaggedCount) {
    }

    /**
     * Totals of the history of a cohort, with no data of any student.
     *
     * @param classesGiven classes counted in the metrics
     * @param averageAttendancePercent mean attendance of the roster, null without data
     * @param flaggedCount students that reached the absence threshold
     * @param measuredStudents students whose percent enters the average
     * @param threshold the absence rule of the cohort that flags a student
     */
    public record Totals(int classesGiven, BigDecimal averageAttendancePercent, int flaggedCount,
                         int measuredStudents, Threshold threshold) {
    }

    /**
     * What one student sees of the history: every class with the student's own mark.
     *
     * @param classes every class, oldest first
     * @param statuses statuses of the cohort, to read the marks
     * @param statusByClass present or absent status id per class id; classes without entry count as absent
     * @param tagsByClass complementary status ids per class id
     * @param observationByClass note per class id
     * @param classesGiven classes counted in the metrics
     * @param metrics absences and attendance percent of the student
     * @param observation general note about the absences of the student, null when none
     */
    public record MyHistory(List<ClassSession> classes, List<AttendanceStatus> statuses,
                            Map<UUID, UUID> statusByClass, Map<UUID, Set<UUID>> tagsByClass,
                            Map<UUID, String> observationByClass, int classesGiven, StudentMetrics metrics,
                            String observation) {
    }

    /**
     * Computes the history of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return matrix, metrics and summary
     */
    @Transactional
    public History getHistory(UUID courseCohortId) {
        accessService.requireRead(courseCohortId);
        return loadHistory(courseCohortId);
    }

    /**
     * Computes the history of a cohort without checking who asks: the caller does it. Every class
     * counts, the QR classes still open too: a student nobody has marked is absent until they register.
     *
     * @param courseCohortId Course Cohort identifier
     * @return matrix, metrics and summary
     */
    @Transactional
    public History loadHistory(UUID courseCohortId) {
        return buildHistory(courseCohortId, true);
    }

    /**
     * Computes the history of a cohort leaving out the QR classes still open, so nobody gets an absence
     * from a class that is still taking attendance. The absence alerts read this one.
     *
     * @param courseCohortId Course Cohort identifier
     * @return matrix, metrics and summary of the closed classes
     */
    @Transactional
    public History loadClosedHistory(UUID courseCohortId) {
        return buildHistory(courseCohortId, false);
    }

    private History buildHistory(UUID courseCohortId, boolean countOpenQrClasses) {
        ResolvedAttendanceContext ctx = resolveAttendanceContext(courseCohortId, countOpenQrClasses);
        Map<UUID, List<AttendanceRecord>> recordsByStudent = recordsByStudent(ctx);

        Map<UUID, String> notes = noteRepository.findByCourseCohortId(courseCohortId).stream()
                .collect(Collectors.toMap(AttendanceStudentNote::getStudentId,
                        AttendanceStudentNote::getObservation));
        List<StudentHistory> rows = rosterService.findRoster(courseCohortId).stream()
                .map(student -> rowOf(student, recordsByStudent.getOrDefault(student.studentId(), List.of()),
                        ctx.countedIds(), ctx.valueByStatus(), ctx.threshold(), notes.get(student.studentId())))
                .toList();

        int flagged = (int) rows.stream().filter(row -> row.metrics().flagged()).count();
        return new History(ctx.classes(), rows, ctx.countedIds().size(), average(rows), flagged);
    }

    /**
     * Computes the totals of the history without names, marks or notes, and without
     * checking who asks: the caller does it. The numbers are the same as
     * {@link #loadHistory(UUID)} gives in its summary.
     *
     * @param courseCohortId Course Cohort identifier
     * @return classes given, average percent and flagged students
     */
    @Transactional
    public Totals loadTotals(UUID courseCohortId) {
        return totals(courseCohortId, resolveAttendanceContext(courseCohortId, true));
    }

    /**
     * Totals of the attendance of a cohort, but only counting the classes inside a
     * date range, both ends inclusive. The same formulas as {@link #loadTotals(UUID)}
     * apply, so {@code classes_given}, {@code average_percent} and
     * {@code flagged_students} match the period. Without classes in the range
     * the result is empty: {@code classes_given = 0}, {@code average_percent}
     * is null, and {@code measured_students = 0}.
     *
     * @param courseCohortId Course Cohort identifier
     * @param from first class date of the range, included
     * @param to last class date of the range, included
     * @return totals of the classes in the range
     */
    @Transactional
    public Totals loadTotalsInRange(UUID courseCohortId, LocalDate from, LocalDate to) {
        return totals(courseCohortId, resolveAttendanceContextInRange(courseCohortId, from, to));
    }

    private Totals totals(UUID courseCohortId, ResolvedAttendanceContext ctx) {
        Map<UUID, List<AttendanceRecord>> recordsByStudent = recordsByStudent(ctx);
        List<StudentHistory> rows = rosterService.findRosterStudentIds(courseCohortId).stream()
                .map(studentId -> rowOf(new RosterStudent(studentId, null, null, null),
                        recordsByStudent.getOrDefault(studentId, List.of()),
                        ctx.countedIds(), ctx.valueByStatus(), ctx.threshold(), null))
                .toList();
        int flagged = (int) rows.stream().filter(row -> row.metrics().flagged()).count();
        int measured = (int) rows.stream().filter(row -> row.metrics().attendancePercent() != null).count();
        return new Totals(ctx.countedIds().size(), average(rows), flagged, measured, ctx.threshold());
    }

    private Map<UUID, List<AttendanceRecord>> recordsByStudent(ResolvedAttendanceContext ctx) {
        return ctx.classes().isEmpty() ? Map.of()
                : recordRepository.findByClassSessionIdIn(ctx.classes().stream().map(ClassSession::getId).toList())
                        .stream().collect(Collectors.groupingBy(AttendanceRecord::getStudentId));
    }

    /**
     * Computes the history of the authenticated student, with no data of other students.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the classes with the student's marks and metrics
     */
    @Transactional
    public MyHistory getMyHistory(UUID courseCohortId) {
        UUID studentId = accessService.currentUserId();
        accessService.requireEnrolledStudent(courseCohortId, studentId);
        ResolvedAttendanceContext ctx = resolveAttendanceContext(courseCohortId, true);

        List<AttendanceRecord> own = ctx.classes().isEmpty() ? List.of()
                : recordRepository.findByClassSessionIdInAndStudentId(
                        ctx.classes().stream().map(ClassSession::getId).toList(), studentId);
        String note = noteRepository.findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .map(AttendanceStudentNote::getObservation).orElse(null);
        StudentHistory row = rowOf(new RosterStudent(studentId, null, null, null), own, ctx.countedIds(), ctx.valueByStatus(),
                ctx.threshold(), note);
        return new MyHistory(ctx.classes(), ctx.config().statuses(), row.statusByClass(), row.tagsByClass(),
                row.observationByClass(), ctx.countedIds().size(), row.metrics(), note);
    }

    private Set<UUID> countedIds(List<ClassSession> classes, boolean countOpenQrClasses) {
        Set<UUID> countedIds = new HashSet<>();
        for (ClassSession session : classes) {
            boolean stillCollecting =
                    session.getMethod().collectsMarksWhileOpen() && session.getStatus() == AttendanceClassStatus.OPEN;
            if (countOpenQrClasses || !stillCollecting) {
                countedIds.add(session.getId());
            }
        }
        return countedIds;
    }

    private ResolvedAttendanceContext resolveAttendanceContext(UUID courseCohortId, boolean countOpenQrClasses) {
        SettingsWithStatuses config = settingsService.load(courseCohortId);
        AttendanceSettings settings = config.settings();
        Threshold threshold = new Threshold(settings.getAbsenceThresholdType(),
                settings.getAbsenceThresholdCount(), settings.getAbsenceThresholdPercent());
        Map<UUID, BigDecimal> valueByStatus = config.statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, AttendanceStatus::getValue));

        List<ClassSession> classes =
                classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(courseCohortId);
        Set<UUID> countedIds = countedIds(classes, countOpenQrClasses);
        return new ResolvedAttendanceContext(config, threshold, valueByStatus, classes, countedIds);
    }

    /**
     * Same context as {@link #resolveAttendanceContext(UUID, boolean)}, but limited to the
     * classes inside a date range, both ends inclusive. Used by the period filter of
     * {@link #loadTotalsInRange(UUID, LocalDate, LocalDate)}.
     *
     * @param courseCohortId course cohort identifier
     * @param from start date inclusive
     * @param to end date inclusive
     * @return resolved attendance context for the date range
     */
    private ResolvedAttendanceContext resolveAttendanceContextInRange(UUID courseCohortId, LocalDate from, LocalDate to) {
        SettingsWithStatuses config = settingsService.load(courseCohortId);
        AttendanceSettings settings = config.settings();
        Threshold threshold = new Threshold(settings.getAbsenceThresholdType(),
                settings.getAbsenceThresholdCount(), settings.getAbsenceThresholdPercent());
        Map<UUID, BigDecimal> valueByStatus = config.statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, AttendanceStatus::getValue));

        List<ClassSession> classes =
                classRepository.findByCourseCohortIdAndClassDateBetween(courseCohortId, from, to);
        Set<UUID> countedIds = countedIds(classes, false);
        return new ResolvedAttendanceContext(config, threshold, valueByStatus, classes, countedIds);
    }

    private record ResolvedAttendanceContext(
            SettingsWithStatuses config,
            Threshold threshold,
            Map<UUID, BigDecimal> valueByStatus,
            List<ClassSession> classes,
            Set<UUID> countedIds) {
    }

    private StudentHistory rowOf(RosterStudent student, List<AttendanceRecord> records, Set<UUID> countedIds,
                                 Map<UUID, BigDecimal> valueByStatus, Threshold threshold, String note) {
        Map<UUID, UUID> statusByClass = new HashMap<>();
        Map<UUID, Set<UUID>> tagsByClass = new HashMap<>();
        Map<UUID, String> observationByClass = new HashMap<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (AttendanceRecord record : records) {
            statusByClass.put(record.getClassSessionId(), record.getStatusId());
            if (!record.getTagIds().isEmpty()) {
                tagsByClass.put(record.getClassSessionId(), Set.copyOf(record.getTagIds()));
            }
            if (record.getObservation() != null) {
                observationByClass.put(record.getClassSessionId(), record.getObservation());
            }
            if (countedIds.contains(record.getClassSessionId())) {
                sum = sum.add(valueByStatus.getOrDefault(record.getStatusId(), BigDecimal.ZERO));
            }
        }
        return new StudentHistory(student, statusByClass, tagsByClass, observationByClass,
                metrics.evaluate(countedIds.size(), sum, threshold), note);
    }

    private BigDecimal average(List<StudentHistory> rows) {
        List<BigDecimal> percents = rows.stream()
                .map(row -> row.metrics().attendancePercent())
                .filter(percent -> percent != null)
                .toList();
        if (percents.isEmpty()) {
            return null;
        }
        return percents.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(percents.size()), PERCENT_SCALE, RoundingMode.HALF_UP);
    }
}
