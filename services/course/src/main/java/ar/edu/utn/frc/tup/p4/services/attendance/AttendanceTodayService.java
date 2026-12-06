package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Tells whether the attendance of today was taken in a cohort. "Today" follows
 * the calendar of the institution, the same one the classes use.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceTodayService {

    /** Class persistence access. */
    private final ClassSessionRepository classRepository;

    /** Clock of the institution. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param classes class persistence access
     * @param attendanceClock clock of the institution
     */
    public AttendanceTodayService(ClassSessionRepository classes, Clock attendanceClock) {
        this.classRepository = classes;
        this.clock = attendanceClock;
    }

    /**
     * Whether the attendance of today was taken. A class created today means it
     * was; without one, it is pending only when today is one of the class days.
     *
     * @param courseCohortId Course Cohort identifier
     * @param classDays the {@code classDays} setting of the cohort: a list or a
     *                  comma separated text of ISO days, or null
     * @return true when a class exists today, false when today is a class day
     *         without one, null when there is no class today
     */
    @Transactional(readOnly = true)
    public Boolean takenToday(UUID courseCohortId, Object classDays) {
        LocalDate today = LocalDate.now(clock);
        if (classRepository.existsByCourseCohortIdAndClassDate(courseCohortId, today)) {
            return Boolean.TRUE;
        }
        return isClassDay(classDays, today) ? Boolean.FALSE : null;
    }

    private static boolean isClassDay(Object classDays, LocalDate day) {
        Stream<?> items;
        if (classDays instanceof Collection<?> list) {
            items = list.stream();
        } else if (classDays instanceof String text) {
            items = Arrays.stream(text.split(","));
        } else {
            return false;
        }
        String name = day.getDayOfWeek().name();
        return items.anyMatch(item -> item instanceof String text
                && name.equals(text.trim().toUpperCase(Locale.ROOT)));
    }
}
