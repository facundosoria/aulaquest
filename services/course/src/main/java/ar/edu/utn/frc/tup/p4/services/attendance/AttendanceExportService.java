package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExportAudit;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExportAuditRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.History;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortMembershipResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Exports the attendance history of a cohort to a CSV file. The data comes
 * from {@link AttendanceHistoryService}, the single place that computes the
 * metrics, and every export is recorded with who asked for it.
 */
@SuppressWarnings({"PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
@Service
public class AttendanceExportService {

    /** Shown for a class without a saved mark, when the cohort has no absent status to name. */
    private static final String ABSENT = "Ausente";

    /** Byte order mark that makes spreadsheet programs read the file as UTF-8. */
    private static final String UTF8_BOM = "﻿";

    /** Separator between values. */
    private static final char SEPARATOR = ',';

    /** Line terminator required by the CSV format. */
    private static final String LINE_END = "\r\n";

    /** Characters that make a spreadsheet read a text value as a formula. */
    private static final String FORMULA_CHARS = "=+-@\t\r";

    /** History computation, with its own read authorization. */
    private final AttendanceHistoryService historyService;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Settings and statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Audit trail persistence. */
    private final AttendanceExportAuditRepository auditRepository;

    /**
     * Creates the service.
     *
     * @param history history computation
     * @param access authorization of the module
     * @param settings settings and statuses service
     * @param audit audit trail persistence
     */
    public AttendanceExportService(AttendanceHistoryService history, AttendanceAccessService access,
                                   AttendanceSettingsService settings, AttendanceExportAuditRepository audit) {
        this.historyService = history;
        this.accessService = access;
        this.settingsService = settings;
        this.auditRepository = audit;
    }

    /**
     * Builds the CSV of a cohort. Only GESTOR and PROFESSOR may export; an
     * archived cohort can still be exported because nothing is written to it.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the UTF-8 file content
     */
    @Transactional
    public byte[] export(UUID courseCohortId) {
        CohortMembership membership = accessService.requireRead(courseCohortId);
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
        }
        History history = historyService.getHistory(courseCohortId);
        Map<UUID, AttendanceStatus> statuses = settingsService.load(courseCohortId).statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, Function.identity()));
        byte[] content = write(history, statuses);

        AttendanceExportAudit audit = new AttendanceExportAudit();
        audit.setCourseCohortId(courseCohortId);
        audit.markCreatedBy(accessService.currentUserId());
        auditRepository.save(audit);
        return content;
    }

    private byte[] write(History history, Map<UUID, AttendanceStatus> statuses) {
        List<ClassSession> classes = history.classes();
        StringBuilder csv = new StringBuilder(UTF8_BOM);

        List<String> header = new ArrayList<>(List.of("Alumno", "Email"));
        classes.forEach(session -> header.add(classTitle(session)));
        header.addAll(List.of("Faltas", "% asistencia", "En alerta"));
        appendRow(csv, header);

        for (StudentHistory student : history.students()) {
            List<String> row = new ArrayList<>();
            row.add(nullToEmpty(student.student().fullName()));
            row.add(nullToEmpty(student.student().email()));
            for (ClassSession session : classes) {
                row.add(cellOf(student, session, statuses));
            }
            row.add(student.metrics().absences().toPlainString());
            row.add(student.metrics().attendancePercent() == null ? ""
                    : student.metrics().attendancePercent().toPlainString());
            row.add(student.metrics().flagged() ? "Sí" : "No");
            appendRow(csv, row);
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String cellOf(StudentHistory student, ClassSession session, Map<UUID, AttendanceStatus> statuses) {
        AttendanceStatus status = statuses.get(student.statusByClass().get(session.getId()));
        String name = status == null ? absentName(statuses) : status.getName();
        String tags = student.tagsByClass().getOrDefault(session.getId(), Set.of()).stream()
                .map(statuses::get)
                .filter(Objects::nonNull)
                .map(AttendanceStatus::getName)
                .sorted()
                .collect(Collectors.joining(", "));
        return tags.isEmpty() ? name : name + " (" + tags + ")";
    }

    private String absentName(Map<UUID, AttendanceStatus> statuses) {
        return statuses.values().stream()
                .filter(status -> AttendanceSettingsService.ABSENT_CODE.equals(status.getCode()))
                .map(AttendanceStatus::getName)
                .findFirst()
                .orElse(ABSENT);
    }

    private void appendRow(StringBuilder csv, List<String> values) {
        csv.append(values.stream().map(this::escape).collect(Collectors.joining(String.valueOf(SEPARATOR))))
                .append(LINE_END);
    }

    /**
     * Quotes a value and neutralizes spreadsheet formulas typed by users.
     *
     * @param value the cell text
     * @return the text ready to sit in a CSV cell
     */
    private String escape(String value) {
        String safe = !value.isEmpty() && FORMULA_CHARS.indexOf(value.charAt(0)) >= 0 ? "'" + value : value;
        boolean needsQuotes = safe.indexOf(SEPARATOR) >= 0 || safe.indexOf('"') >= 0
                || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0;
        return needsQuotes ? '"' + safe.replace("\"", "\"\"") + '"' : safe;
    }

    private String classTitle(ClassSession session) {
        String date = session.getClassDate().toString();
        return session.getLabel() == null || session.getLabel().isBlank() ? date : date + " " + session.getLabel();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
