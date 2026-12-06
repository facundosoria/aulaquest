package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseSectionsSyncPerformanceTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private SectionRepository sections;

    @Mock
    private NodeRepository nodes;

    @Mock
    private NodePrerequisiteRepository edges;

    @Mock
    private SectionPrerequisiteRepository sectionEdges;

    @Mock
    private CourseSectionsClient courseSections;

    @Mock
    private CoursesMaterialClient courseActivities;

    @Mock
    private GraphValidator validator;

    @Test
    void reconcilesTwentySectionsWithOneCoursesCallUnderFiveHundredMilliseconds() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        List<CourseSection> catalog = java.util.stream.IntStream.range(0, 20)
                .mapToObj(index -> new CourseSection(UUID.randomUUID(), "Section " + index, index))
                .toList();
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(cohortId)).thenReturn(Optional.of(roadmap));
        when(roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(cohortId, SectionSource.COURSE))
                .thenReturn(List.of(roadmap));
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of());
        when(sections.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(courseSections.sectionsOf(cohortId)).thenReturn(catalog);
        CourseSectionSyncService service = new CourseSectionSyncService(courseSections, courseActivities,
                new CourseSectionsReconciliationService(roadmaps, sections, nodes, edges, sectionEdges,
                        new BoundaryNodeService(nodes)),
                validator);
        long startedAt = System.nanoTime();
        var result = service.sync(cohortId);
        long elapsedNanos = System.nanoTime() - startedAt;

        assertThat(result.created()).isEqualTo(20);
        assertThat(elapsedNanos).isLessThan(500_000_000L);
        verify(courseSections, times(1)).sectionsOf(cohortId);
        verify(sections, times(20)).save(any());
    }
}
