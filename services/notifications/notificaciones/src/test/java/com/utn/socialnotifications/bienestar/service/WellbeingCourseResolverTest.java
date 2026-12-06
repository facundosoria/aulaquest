package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.exception.UnresolvedCurriculumException;
import com.utn.socialnotifications.bienestar.port.CurriculumPort;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingCourseResolverTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final String CHALLENGE = "ch-1";

    private CurriculumPort curriculumPort;
    private CourseRosterRepository rosterRepository;
    private WellbeingCourseResolver resolver;

    @BeforeEach
    void setUp() {
        curriculumPort = mock(CurriculumPort.class);
        rosterRepository = mock(CourseRosterRepository.class);
        when(curriculumPort.locate(CHALLENGE)).thenReturn(Optional.empty());
        when(rosterRepository.findByStudentIdAndPhase(STUDENT, RosterPhase.ACTIVE)).thenReturn(List.of());
        resolver = new WellbeingCourseResolver(curriculumPort, rosterRepository);
    }

    @Test
    void theCourseOnTheEventWins() {
        UUID resolved = resolver.resolve(STUDENT, CHALLENGE, COURSE);

        assertEquals(COURSE, resolved);
    }

    @Test
    void fallsBackToTheCurriculumWhenTheEventHasNoCourse() {
        when(curriculumPort.locate(CHALLENGE))
                .thenReturn(Optional.of(new CurriculumPort.ChallengePlacement(COURSE, true)));

        assertEquals(COURSE, resolver.resolve(STUDENT, CHALLENGE, null));
    }

    @Test
    void usesTheOnlyActiveEnrollmentWhenNothingElseIsKnown() {
        when(rosterRepository.findByStudentIdAndPhase(STUDENT, RosterPhase.ACTIVE))
                .thenReturn(List.of(new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE)));

        assertEquals(COURSE, resolver.resolve(STUDENT, CHALLENGE, null));
    }

    @Test
    void doesNotGuessWhenTheStudentHasTwoActiveCourses() {
        when(rosterRepository.findByStudentIdAndPhase(STUDENT, RosterPhase.ACTIVE)).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ACTIVE),
                new CourseRosterEntry(OTHER, STUDENT, RosterPhase.ACTIVE)));

        assertThrows(UnresolvedCurriculumException.class, () -> resolver.resolve(STUDENT, CHALLENGE, null));
    }
}
