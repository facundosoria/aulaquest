package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.History;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Ranks the students of a cohort by attendance percent. Staff and the students enabled in the
 * attendance of the cohort may read it.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceRankingService {

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Source of the per-student percent. */
    private final AttendanceHistoryService historyService;

    /**
     * Creates the service.
     *
     * @param access authorization of the module
     * @param history history service
     */
    public AttendanceRankingService(AttendanceAccessService access, AttendanceHistoryService history) {
        this.accessService = access;
        this.historyService = history;
    }

    /**
     * A student in the ranking.
     *
     * @param position place of the student; students with the same percent share it
     * @param studentId user identifier of the student
     * @param fullName display name, null when none is known
     * @param attendancePercent attendance percent, null while no class was given
     */
    public record RankingEntry(int position, UUID studentId, String fullName, BigDecimal attendancePercent) {
    }

    /**
     * Ranking of a cohort.
     *
     * @param entries students from the best attendance to the worst
     * @param classesGiven classes counted in the percent
     */
    public record Ranking(List<RankingEntry> entries, int classesGiven) {
    }

    /**
     * Builds the ranking of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return students ordered by attendance percent, ties broken by name
     */
    @Transactional
    public Ranking getRanking(UUID courseCohortId) {
        accessService.requireReadOrStudent(courseCohortId);
        History history = historyService.loadHistory(courseCohortId);
        Comparator<StudentHistory> byPercent = Comparator.comparing(
                (StudentHistory row) -> row.metrics().attendancePercent(),
                Comparator.nullsLast(Comparator.reverseOrder()));
        Comparator<StudentHistory> byName = Comparator.comparing(
                (StudentHistory row) -> nameOf(row), String.CASE_INSENSITIVE_ORDER);
        List<StudentHistory> sorted = history.students().stream().sorted(byPercent.thenComparing(byName)).toList();

        List<RankingEntry> entries = new ArrayList<>();
        for (int index = 0; index < sorted.size(); index++) {
            StudentHistory row = sorted.get(index);
            BigDecimal percent = row.metrics().attendancePercent();
            int position = index + 1;
            if (index > 0 && sameValue(percent, entries.get(index - 1).attendancePercent())) {
                position = entries.get(index - 1).position();
            }
            entries.add(new RankingEntry(position, row.student().studentId(), row.student().fullName(), percent));
        }
        return new Ranking(entries, history.classesGiven());
    }

    private String nameOf(StudentHistory row) {
        return row.student().fullName() == null ? "" : row.student().fullName();
    }

    private boolean sameValue(BigDecimal first, BigDecimal second) {
        if (first == null || second == null) {
            return first == null && second == null;
        }
        return first.compareTo(second) == 0;
    }
}
