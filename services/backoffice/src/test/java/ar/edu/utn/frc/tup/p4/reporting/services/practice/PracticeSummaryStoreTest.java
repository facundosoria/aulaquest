package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.dtos.practice.PracticeSummaryResponse;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.PracticeCourseSummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.PracticeCourseSummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeSummaryStore")
class PracticeSummaryStoreTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-05T12:00:00Z");

    @Mock
    private CourseOrganizationRepository courses;

    @Mock
    private PracticeCourseSummaryRepository summaries;

    @Mock
    private TenantContext tenantContext;

    private PracticeSummaryStore store;

    @BeforeEach
    void setUp() {
        store = new PracticeSummaryStore(courses, summaries, tenantContext);
    }

    @Test
    @DisplayName("coursesToRefresh - applies the system scope, then lists the courses sorted by id")
    void coursesToRefresh_appliesTheSystemScopeBeforeReading() {
        // GIVEN
        CourseOrganization course = new CourseOrganization();
        course.setCourseId("C-1");
        when(courses.findAll(Sort.by("courseId"))).thenReturn(List.of(course));

        // WHEN
        List<CourseOrganization> listed = store.coursesToRefresh();

        // THEN
        assertEquals(List.of(course), listed);
        InOrder order = inOrder(tenantContext, courses);
        order.verify(tenantContext).applySystemScope();
        order.verify(courses).findAll(Sort.by("courseId"));
    }

    @Test
    @DisplayName("save - applies the system scope and replaces the counters of the course")
    void save_replacesTheCountersOfTheCourse() {
        // GIVEN
        PracticeSummaryResponse.Attempts attempts = new PracticeSummaryResponse.Attempts();
        attempts.setTotal(10);
        attempts.setSubmitted(8);
        attempts.setLate(2);

        // WHEN
        store.save("C-1", ORGANIZATION, attempts, NOW);

        // THEN
        ArgumentCaptor<PracticeCourseSummary> saved = ArgumentCaptor.forClass(PracticeCourseSummary.class);
        InOrder order = inOrder(tenantContext, summaries);
        order.verify(tenantContext).applySystemScope();
        order.verify(summaries).save(saved.capture());
        assertEquals("C-1", saved.getValue().getCourseId());
        assertEquals(ORGANIZATION, saved.getValue().getOrganizationId());
        assertEquals(10, saved.getValue().getAttemptsTotal());
        assertEquals(8, saved.getValue().getAttemptsSubmitted());
        assertEquals(2, saved.getValue().getAttemptsLate());
        assertEquals(NOW, saved.getValue().getSyncedAt());
    }

    @Test
    @DisplayName("remove - applies the system scope and forgets the course")
    void remove_forgetsTheCourse() {
        // WHEN
        store.remove("C-1");

        // THEN
        InOrder order = inOrder(tenantContext, summaries);
        order.verify(tenantContext).applySystemScope();
        order.verify(summaries).deleteById("C-1");
    }
}
