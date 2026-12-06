package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.panel.TeacherPanelResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.services.TeacherPanelService;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesBalanceStore;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesSeeder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

// Not transactional on purpose: the report transaction of
// TeacherPanelServiceImpl validates the access first and is closed when the
// lives are read, in one short query. Asking T08 never happens here: the
// students without lives are handed to the background seed, so the panel
// adds no latency and holds no connection while T08 answers (with Open
// Session In View the request keeps its connection until it ends); what the
// seed stores shows on the next refresh. The lives are extra data: if they
// cannot be read the panel is still served with null lives (the front then
// shows "veces agotadas").
/**
 * Teacher panel with the current lives of each student (HU24, V51).
 */
@Slf4j
@Service
@Primary
@RequiredArgsConstructor
public class LivesAwareTeacherPanelService implements TeacherPanelService {

    /** Report of the course, inside its own read-only transaction. */
    private final TeacherPanelServiceImpl teacherPanelService;

    /** Stored balances of the cohort. */
    private final StudentLivesBalanceStore livesStore;

    /** Background seed from T08 of the students without lives. */
    private final StudentLivesSeeder livesSeeder;

    /**
     * Retrieves the teacher panel of a course with the lives of its students.
     *
     * @param courseId identifier of the course
     * @return the panel; a student without stored lives has null
     */
    @Override
    public TeacherPanelResponseDto getTeacherPanel(String courseId) {
        TeacherPanelResponseDto panel = teacherPanelService.getTeacherPanel(courseId);
        List<StudentActivitySummaryDto> students = panel.getStudents();
        if (students == null || students.isEmpty()) {
            return panel;
        }
        Optional<Map<String, StudentLivesBalance>> stored = storedBalances(panel.getCourseId());
        if (stored.isEmpty()) {
            return panel;
        }
        List<String> studentIds = new ArrayList<>();
        for (StudentActivitySummaryDto student : students) {
            StudentLivesBalance balance = stored.get().get(Objects.toString(student.getStudentId(), ""));
            if (balance != null) {
                student.setCurrentLives(balance.getCurrentLives());
            }
            if (student.getStudentId() != null) {
                studentIds.add(student.getStudentId());
            }
        }
        livesSeeder.requestSeed(panel.getCourseId(), studentIds, stored.get());
        return panel;
    }

    // Without the stored balances nothing is seeded either: every student
    // would look new and T08 would be asked for rows that may exist.
    /**
     * Stored balances of the course, or empty when they cannot be read.
     *
     * @param courseId course of the panel, already authorized
     * @return balances by student id
     */
    private Optional<Map<String, StudentLivesBalance>> storedBalances(String courseId) {
        try {
            return Optional.of(livesStore.findByCourse(courseId));
        } catch (DataAccessException | TransactionException unreadable) {
            log.warn("Lives of course {} could not be read ({}): the panel goes without them",
                    courseId, unreadable.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
