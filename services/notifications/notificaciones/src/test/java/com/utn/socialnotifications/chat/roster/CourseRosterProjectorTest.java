package com.utn.socialnotifications.chat.roster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.eligibility.EligibilityResponse;
import com.utn.socialnotifications.chat.eligibility.EligibilityService;
import com.utn.socialnotifications.chat.roster.repository.CourseRosterProcessedEventRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class CourseRosterProjectorTest {

    private static final UUID ADA = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID BEA = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID LOW = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HIGH = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Autowired
    private CourseRosterProjector projector;

    @Autowired
    private CourseRosterRepository roster;

    @Autowired
    private CourseRosterProcessedEventRepository processedEventRepository;

    @Autowired
    private EligibilityService eligibility;

    @Test
    void theSmallestSharedCohortIsTheAnswer() {
        projector.enrollActive(HIGH, ADA);
        projector.enrollActive(HIGH, BEA);
        projector.enrollActive(LOW, ADA);
        projector.enrollActive(LOW, BEA);

        EligibilityResponse answer = eligibility.check(ADA, BEA);

        assertTrue(answer.eligible());
        assertEquals(LOW, answer.sharedActiveCourseId());
    }

    @Test
    void askingOneselfIsNotEligible() {
        projector.enrollActive(LOW, ADA);

        assertFalse(eligibility.check(ADA, ADA).eligible());
    }

    @Test
    void aDuplicateEnrollmentEventDoesNotInsertASecondRow() {
        projector.apply(CourseRosterProjector.STUDENT_ENROLLED, LOW, ADA);
        projector.apply(CourseRosterProjector.STUDENT_ENROLLED, LOW, ADA);

        assertEquals(1, roster.findByCourseCohortId(LOW).size());
        assertEquals(RosterPhase.ACTIVE, roster.findById(new CourseRosterId(LOW, ADA)).orElseThrow().getPhase());
    }

    @Test
    void archivingOrDisablingTwiceLeavesASingleClosedRow() {
        projector.apply(CourseRosterProjector.STUDENT_ENROLLED, LOW, ADA);
        projector.apply(CourseRosterProjector.COHORT_ARCHIVED, LOW, null);
        projector.apply(CourseRosterProjector.COHORT_ARCHIVED, LOW, null);
        assertEquals(RosterPhase.ARCHIVED, roster.findById(new CourseRosterId(LOW, ADA)).orElseThrow().getPhase());

        projector.apply(CourseRosterProjector.STUDENT_ENROLLED, HIGH, ADA);
        projector.apply(CourseRosterProjector.COHORT_DISABLED, HIGH, null);
        projector.apply(CourseRosterProjector.COHORT_DISABLED, HIGH, null);

        assertEquals(1, roster.findByCourseCohortId(HIGH).size());
        assertEquals(RosterPhase.DISABLED, roster.findById(new CourseRosterId(HIGH, ADA)).orElseThrow().getPhase());
    }

    @Test
    void aRepeatedEnrollmentDoesNotInsertASecondRow() {
        projector.enrollActive(LOW, ADA);
        projector.enrollActive(LOW, ADA);

        assertEquals(1, roster.findByCourseCohortId(LOW).size());
    }

    @Test
    void anEnrollmentAfterArchiveStaysClosed() {
        projector.enrollActive(LOW, ADA);
        projector.apply(CourseRosterProjector.COHORT_ARCHIVED, LOW, null);
        projector.apply(CourseRosterProjector.STUDENT_ENROLLED, LOW, BEA);

        assertEquals(RosterPhase.ARCHIVED, roster.findById(new CourseRosterId(LOW, BEA)).orElseThrow().getPhase());
        assertFalse(eligibility.check(ADA, BEA).eligible());
    }

    @Test
    void activatingReopensAClosedCohort() {
        projector.enrollActive(LOW, ADA);
        projector.enrollActive(LOW, BEA);
        projector.apply(CourseRosterProjector.COURSE_DISABLED, LOW, null);
        assertEquals(RosterPhase.DISABLED, roster.findById(new CourseRosterId(LOW, ADA)).orElseThrow().getPhase());

        projector.apply(CourseRosterProjector.COHORT_ACTIVATED, LOW, null);

        assertTrue(eligibility.check(ADA, BEA).eligible());
    }

    @Test
    void anEventWithSameEventIdIsProcessedOnlyOnce() {
        UUID eventId = UUID.randomUUID();
        projector.apply(eventId, CourseRosterProjector.STUDENT_ENROLLED, LOW, ADA);
        assertTrue(processedEventRepository.existsByEventId(eventId));

        projector.apply(eventId, CourseRosterProjector.COHORT_ARCHIVED, LOW, null);

        assertEquals(RosterPhase.ACTIVE, roster.findById(new CourseRosterId(LOW, ADA)).orElseThrow().getPhase(),
                "The second call with identical event_id must be discarded as duplicate");
    }
}
