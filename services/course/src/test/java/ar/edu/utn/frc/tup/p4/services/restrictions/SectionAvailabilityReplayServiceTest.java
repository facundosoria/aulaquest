package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SectionAvailabilityReplayServiceTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private ContentRestrictionSetRepository restrictionSetRepository;

    @Mock
    private OutboxEventPublisher outbox;

    @Mock
    private SectionAccessPolicy accessPolicy;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    private SectionAvailabilityReplayService service;

    private CourseCohort cohort;
    private CourseSection section;
    private final UUID cohortId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID organizationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new SectionAvailabilityReplayService(
                cohortRepository, restrictionSetRepository, outbox,
                accessPolicy, currentUserProvider, professorRepository);

        CourseBase courseBase = org.mockito.Mockito.mock(CourseBase.class);
        org.mockito.Mockito.lenient().when(courseBase.getOrganizationId()).thenReturn(organizationId);

        cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setCourseBase(courseBase);
        cohort.setStatus(CohortStatus.ACTIVE);
        cohort.setActive(true);

        section = new CourseSection();
        section.setId(sectionId);
        section.setCourseCohort(cohort);
        section.setActive(true);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void replayActiveSectionAvailabilitiesAdminScansCohortsAndEmitsSnapshots() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        OffsetDateTime until = OffsetDateTime.parse("2026-11-08T11:00:00Z");

        ContentRestrictionSet setWithDate = new ContentRestrictionSet(section, userId);
        setWithDate.addCondition(ContentRestrictionCondition.date(from, until, 0, userId));

        CourseSection inactiveSection = new CourseSection();
        inactiveSection.setId(UUID.randomUUID());
        inactiveSection.setCourseCohort(cohort);
        inactiveSection.setActive(false);
        ContentRestrictionSet setInactiveSection = new ContentRestrictionSet(inactiveSection, userId);
        setInactiveSection.addCondition(ContentRestrictionCondition.date(from, until, 0, userId));

        when(accessPolicy.canReplayAnyCohortAvailability()).thenReturn(true);
        when(cohortRepository.findAllByActiveTrueAndStatus(CohortStatus.ACTIVE))
                .thenReturn(List.of(cohort));
        when(restrictionSetRepository.findByCourseSectionCourseCohortIdAndActiveTrue(cohortId))
                .thenReturn(List.of(setWithDate, setInactiveSection));

        int count = service.replayActiveSectionAvailabilities();

        assertThat(count).isEqualTo(1);
        ArgumentCaptor<EventEnvelope> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(outbox).publish(eq(cohortId.toString()), eventCaptor.capture());
        EventEnvelope captured = eventCaptor.getValue();
        assertThat(captured.eventType()).isEqualTo("COURSE_SECTION_AVAILABILITY_CHANGED");
        CourseSectionAvailabilityChanged payload = (CourseSectionAvailabilityChanged) captured.payload();
        assertThat(payload.courseCohortId()).isEqualTo(cohortId);
        assertThat(payload.sectionId()).isEqualTo(sectionId);
        assertThat(payload.availableFrom()).isEqualTo(from.toInstant());
        assertThat(payload.availableUntil()).isEqualTo(until.toInstant());
    }

    @Test
    void replayActiveSectionAvailabilitiesGestorScansOnlyAssignedCohorts() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        ContentRestrictionSet setWithDate = new ContentRestrictionSet(section, userId);
        setWithDate.addCondition(ContentRestrictionCondition.date(from, null, 0, userId));

        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(professorRepository.findActiveCohortsByProfessorIdAndRoles(
                eq(userId), eq(List.of(CohortProfessorRole.GESTOR, CohortProfessorRole.PROFESSOR)),
                eq(CohortStatus.ACTIVE), any()))
                .thenReturn(List.of(cohort));
        when(restrictionSetRepository.findByCourseSectionCourseCohortIdAndActiveTrue(cohortId))
                .thenReturn(List.of(setWithDate));

        int count = service.replayActiveSectionAvailabilities();

        assertThat(count).isEqualTo(1);
        verify(outbox).publish(eq(cohortId.toString()), any());
    }

    @Test
    void replayForCohortVerifiesAccessAndEmitsSnapshots() {
        OffsetDateTime from = OffsetDateTime.parse("2026-11-08T10:00:00Z");
        ContentRestrictionSet setWithDate = new ContentRestrictionSet(section, userId);
        setWithDate.addCondition(ContentRestrictionCondition.date(from, null, 0, userId));

        when(accessPolicy.requireActiveCohort(cohortId)).thenReturn(cohort);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(restrictionSetRepository.findByCourseSectionCourseCohortIdAndActiveTrue(cohortId))
                .thenReturn(List.of(setWithDate));

        int count = service.replayForCohort(cohortId);

        assertThat(count).isEqualTo(1);
        verify(accessPolicy).assertCanWrite(cohortId, userId);
        verify(outbox).publish(eq(cohortId.toString()), any());
    }

    @Test
    void replayForCohortUnauthorizedGestorThrowsForbidden() {
        when(accessPolicy.requireActiveCohort(cohortId)).thenReturn(cohort);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "User is not allowed to manage this Course Cohort"))
                .when(accessPolicy).assertCanWrite(cohortId, userId);

        assertThrows(ResponseStatusException.class, () -> service.replayForCohort(cohortId));
        verify(outbox, never()).publish(any(), any());
    }
}
