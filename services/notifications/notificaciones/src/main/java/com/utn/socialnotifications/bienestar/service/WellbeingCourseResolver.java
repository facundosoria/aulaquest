package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.exception.UnresolvedCurriculumException;
import com.utn.socialnotifications.bienestar.port.CurriculumPort;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Places a challenge in a course using only data this service already has.
 *
 * <p>Order: the course carried by the event, then the curriculum port, then the single active
 * enrollment of the student. Two or more active courses are not guessed: attaching the activity to
 * the wrong course would corrupt the score.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCourseResolver {

    /** One active course is unambiguous. Two or more are not. */
    private static final int SINGLE_COURSE = 1;

    /** Curriculum placement, simulated until Roadmap publishes the mapping. */
    private final CurriculumPort curriculumPort;

    /** Enrollments already projected from courses.events. */
    private final CourseRosterRepository rosterRepository;

    /**
     * Creates the resolver.
     *
     * @param curriculum curriculum placement.
     * @param roster projected enrollments.
     */
    public WellbeingCourseResolver(final CurriculumPort curriculum, final CourseRosterRepository roster) {
        this.curriculumPort = Objects.requireNonNull(curriculum, "curriculum must not be null");
        this.rosterRepository = Objects.requireNonNull(roster, "roster must not be null");
    }

    /**
     * Resolves the course of one challenge.
     *
     * @param studentId student identifier.
     * @param challengeId challenge identifier.
     * @param courseFromEvent course carried by the event; null when the producer did not send one.
     * @return course identifier.
     * @throws UnresolvedCurriculumException when the course cannot be placed without guessing.
     */
    public UUID resolve(final UUID studentId, final String challengeId, final UUID courseFromEvent) {
        if (courseFromEvent != null) {
            return courseFromEvent;
        }
        final UUID fromCurriculum = curriculumPort.locate(challengeId)
                .map(CurriculumPort.ChallengePlacement::courseId)
                .orElse(null);
        if (fromCurriculum != null) {
            return fromCurriculum;
        }
        final Set<UUID> activeCourses = new LinkedHashSet<>();
        for (final CourseRosterEntry entry : rosterRepository.findByStudentIdAndPhase(studentId,
                RosterPhase.ACTIVE)) {
            activeCourses.add(entry.getCourseCohortId());
        }
        if (activeCourses.size() == SINGLE_COURSE) {
            return activeCourses.iterator().next();
        }
        throw new UnresolvedCurriculumException(challengeId);
    }
}
