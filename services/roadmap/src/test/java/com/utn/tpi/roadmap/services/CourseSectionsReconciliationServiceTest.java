package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseSectionsReconciliationServiceTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private SectionRepository sections;

    @Mock
    private NodeRepository nodes;

    @Mock
    private NodePrerequisiteRepository edges;

    @Mock
    private BoundaryNodeService boundaryNodes;

    @InjectMocks
    private CourseSectionsReconciliationService service;

    @Test
    void createsMissingAndRenamesLinkedSectionsWithoutReplacingExistingUnits() {
        UUID cohortId = UUID.randomUUID();
        UUID existingCourseSectionId = UUID.randomUUID();
        UUID newCourseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, existingCourseSectionId, "Old title", 1);
        SectionEntity manual = section(roadmap, null, "Manual unit", 2);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing, manual));
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(existingCourseSectionId, "Renamed title", 2),
                new CourseSection(newCourseSectionId, "New unit", 0)));

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.linked()).isZero();
        assertThat(result.renamed()).isEqualTo(1);
        assertThat(result.reordered()).isEqualTo(1);
        assertThat(result.unchanged()).isZero();
        assertThat(existing.getName()).isEqualTo("Renamed title");
        assertThat(existing.getCourseSectionId()).isEqualTo(existingCourseSectionId);
        assertThat(existing.getSortOrder()).isEqualTo(3);
        assertThat(manual.getName()).isEqualTo("Manual unit");

        ArgumentCaptor<SectionEntity> created = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections).save(created.capture());
        assertThat(created.getValue().getRoadmap()).isSameAs(roadmap);
        assertThat(created.getValue().getCourseSectionId()).isEqualTo(newCourseSectionId);
        assertThat(created.getValue().getName()).isEqualTo("New unit");
        assertThat(created.getValue().getSortOrder()).isEqualTo(1);
    }

    @Test
    void leavesUnchangedSectionsUntouched() {
        UUID cohortId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, courseSectionId, "Same title", 2);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(courseSectionId, "Same title", 1)));

        assertThat(result.created()).isZero();
        assertThat(result.linked()).isZero();
        assertThat(result.renamed()).isZero();
        assertThat(result.reordered()).isZero();
        assertThat(result.unchanged()).isEqualTo(1);
        verify(sections, never()).save(any());
    }

    @Test
    void hidingASectionKeepsItsUnitHiddenInsteadOfGivingItUp() {
        UUID cohortId = UUID.randomUUID();
        UUID hiddenCourseSectionId = UUID.randomUUID();
        UUID newHiddenCourseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, hiddenCourseSectionId, "Unidad I", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing));
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(hiddenCourseSectionId, "Unidad I", 0, false),
                new CourseSection(newHiddenCourseSectionId, "Unidad II", 1, false)));

        assertThat(result.removed()).isZero();
        assertThat(result.unchanged()).isZero();
        assertThat(result.created()).isEqualTo(1);
        assertThat(existing.isVisible()).isFalse();
        assertThat(existing.getName()).isEqualTo("Unidad I");
        ArgumentCaptor<SectionEntity> created = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections).save(created.capture());
        assertThat(created.getValue().getCourseSectionId()).isEqualTo(newHiddenCourseSectionId);
        assertThat(created.getValue().isVisible()).isFalse();
    }

    @Test
    void showingAHiddenSectionAgainMakesItsUnitVisible() {
        UUID cohortId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, courseSectionId, "Unidad I", 1);
        existing.setVisible(false);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(courseSectionId, "Unidad I", 0)));

        assertThat(existing.isVisible()).isTrue();
        assertThat(result.unchanged()).isZero();
        assertThat(result.removed()).isZero();
    }

    @Test
    void linksLegacyInitMvpSectionsByExactNameAndOrderWithoutReplacingGraphSections() {
        UUID cohortId = UUID.randomUUID();
        UUID firstCourseSectionId = UUID.randomUUID();
        UUID secondCourseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity first = section(roadmap, null, "Practice", 1);
        SectionEntity second = section(roadmap, null, "Practice (2)", 2);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(first, second));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(firstCourseSectionId, "Practice", 0),
                new CourseSection(secondCourseSectionId, "Practice", 1)));

        assertThat(result.linked()).isEqualTo(2);
        assertThat(result.created()).isZero();
        assertThat(result.renamed()).isZero();
        assertThat(first.getCourseSectionId()).isEqualTo(firstCourseSectionId);
        assertThat(second.getCourseSectionId()).isEqualTo(secondCourseSectionId);
        verify(sections, never()).save(any());
    }

    @Test
    void doesNotLinkLegacySectionsWhenNameDoesNotMatchTheirCoursesPosition() {
        UUID cohortId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity legacy = section(roadmap, null, "Unrelated unit", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(legacy));
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(courseSectionId, "Course unit", 0)));

        assertThat(result.linked()).isZero();
        assertThat(result.created()).isEqualTo(1);
        assertThat(legacy.getCourseSectionId()).isNull();
    }

    @Test
    void rejectsAmbiguousLegacySectionsAtTheSameNameAndOrder() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity first = section(roadmap, null, "Unit", 1);
        SectionEntity second = section(roadmap, null, "Unit", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(first, second));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.reconcile(cohortId, List.of(
                        new CourseSection(UUID.randomUUID(), "Unit", 0))))
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
        assertThat(first.getCourseSectionId()).isNull();
        assertThat(second.getCourseSectionId()).isNull();
    }

    @Test
    void rejectsDuplicateExternalIdsBeforeTouchingRoadmaps() {
        UUID cohortId = UUID.randomUUID();
        UUID duplicateId = UUID.randomUUID();

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.reconcile(cohortId, List.of(
                        new CourseSection(duplicateId, "First title", 0),
                        new CourseSection(duplicateId, "Second title", 1))))
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
        verify(roadmaps, never()).findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(any(), any());
    }

    @Test
    void rejectsRootSectionsSharingTheSamePositionNamingTheUnit() {
        UUID cohortId = UUID.randomUUID();

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.reconcile(cohortId, List.of(
                        new CourseSection(UUID.randomUUID(), "Unidad I", 0),
                        new CourseSection(UUID.randomUUID(), "Unidad II", 0))))
                .satisfies(error -> {
                    assertThat(error.getStatusCode().value()).isEqualTo(400);
                    assertThat(error.getArgs()).containsExactly("Unidad II", 0);
                });
        verify(roadmaps, never()).findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(any(), any());
    }

    @Test
    void emptyCatalogDoesNotCreateOrDeleteRoadmapUnits() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, UUID.randomUUID(), "Existing unit", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of());

        assertThat(result.created()).isZero();
        assertThat(result.renamed()).isZero();
        assertThat(result.reordered()).isZero();
        assertThat(existing.getCourseSectionId()).isNotNull();
        verify(sections, never()).save(any());
    }

    @Test
    void emptyCatalogDoesNotCreateAnEmptyRoadmap() {
        UUID cohortId = UUID.randomUUID();
        when(roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(cohortId, SectionSource.COURSE))
                .thenReturn(List.of());
        when(roadmaps.findAllByCourseCohortId(cohortId)).thenReturn(List.of());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.reconcile(cohortId, List.of()))
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
        verify(roadmaps, never()).save(any());
    }

    // --- T-19.3: varios roadmaps por curso ---

    @Test
    void syncsEveryCourseRoadmapAndSumsTheCounts() {
        UUID cohortId = UUID.randomUUID();
        UUID courseSectionId = UUID.randomUUID();
        RoadmapEntity first = new RoadmapEntity();
        RoadmapEntity second = new RoadmapEntity();
        courseRoadmaps(cohortId, first, second);
        when(sections.findByRoadmapOrderBySortOrderAsc(any(RoadmapEntity.class))).thenReturn(List.of());
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(courseSectionId, "Unidad 1", 0)));

        // Una unidad nueva en cada roadmap COURSE.
        assertThat(result.created()).isEqualTo(2);
        ArgumentCaptor<SectionEntity> saved = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(SectionEntity::getRoadmap).containsExactlyInAnyOrder(first, second);
    }

    /** Dos syncs del mismo curso no se traban si cada uno bloquea los roadmaps en el mismo orden (el del finder). */
    @Test
    void locksTheCourseRoadmapsInTheOrderTheFinderReturnsThem() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity first = roadmapWithId();
        RoadmapEntity second = roadmapWithId();
        RoadmapEntity third = roadmapWithId();
        courseRoadmaps(cohortId, first, second, third);
        when(sections.findByRoadmapOrderBySortOrderAsc(any(RoadmapEntity.class))).thenReturn(List.of());
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.reconcile(cohortId, List.of(new CourseSection(UUID.randomUUID(), "Unidad 1", 0)));

        InOrder locks = inOrder(roadmaps);
        locks.verify(roadmaps).findByIdForUpdate(first.getId());
        locks.verify(roadmaps).findByIdForUpdate(second.getId());
        locks.verify(roadmaps).findByIdForUpdate(third.getId());
    }

    @Test
    void doesNothingWhenTheCohortHasOnlyRoadmapsWithOwnSections() {
        UUID cohortId = UUID.randomUUID();
        RoadmapEntity own = new RoadmapEntity();
        own.setSectionSource(SectionSource.OWN);
        when(roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(cohortId, SectionSource.COURSE))
                .thenReturn(List.of());
        when(roadmaps.findAllByCourseCohortId(cohortId)).thenReturn(List.of(own));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(UUID.randomUUID(), "Unidad 1", 0)));

        assertThat(result).isEqualTo(CourseSectionsReconciliationService.ReconciliationResult.empty());
        verify(sections, never()).save(any());
        verify(sections, never()).findByRoadmapOrderBySortOrderAsc(any());
    }

    @Test
    void createsThePrimaryRoadmapForACohortWithoutAnyWhenCoursesHasSections() {
        UUID cohortId = UUID.randomUUID();
        when(roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(cohortId, SectionSource.COURSE))
                .thenReturn(List.of());
        when(roadmaps.findAllByCourseCohortId(cohortId)).thenReturn(List.of());
        when(roadmaps.save(any(RoadmapEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(sections.findByRoadmapOrderBySortOrderAsc(any(RoadmapEntity.class))).thenReturn(List.of());
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(UUID.randomUUID(), "Unidad 1", 0)));

        assertThat(result.created()).isEqualTo(1);
        ArgumentCaptor<RoadmapEntity> createdRoadmap = ArgumentCaptor.forClass(RoadmapEntity.class);
        verify(roadmaps).save(createdRoadmap.capture());
        assertThat(createdRoadmap.getValue().isPrimary()).isTrue();
        assertThat(createdRoadmap.getValue().getSectionSource()).isEqualTo(SectionSource.COURSE);
    }

    private RoadmapEntity roadmapWithId() {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", UUID.randomUUID());
        return roadmap;
    }

    /** Courses no exige un mínimo: un título de un carácter se sincroniza como cualquier otro. */
    @Test
    void shortSectionTitleSyncsLikeAnyOther() {
        UUID cohortId = UUID.randomUUID();
        UUID shortId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of());
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(shortId, "a", 0)));

        assertThat(result.created()).isEqualTo(1);
        ArgumentCaptor<SectionEntity> created = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections).save(created.capture());
        assertThat(created.getValue().getCourseSectionId()).isEqualTo(shortId);
        assertThat(created.getValue().getName()).isEqualTo("a");
    }

    /** Dos títulos cortos iguales se distinguen con el sufijo de siempre. */
    @Test
    void repeatedShortSectionTitlesAreMadeUnique() {
        UUID cohortId = UUID.randomUUID();
        UUID existingCourseSectionId = UUID.randomUUID();
        UUID newCourseSectionId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity existing = section(roadmap, existingCourseSectionId, "a", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(existing));
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(existingCourseSectionId, "a", 0),
                new CourseSection(newCourseSectionId, "a", 1)));

        assertThat(result.created()).isEqualTo(1);
        assertThat(existing.getName()).isEqualTo("a");
        ArgumentCaptor<SectionEntity> created = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections).save(created.capture());
        assertThat(created.getValue().getName()).isEqualTo("a (2)");
    }

    @Test
    void shortSubsectionTitleCreatesItsZone() {
        UUID cohortId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        UUID zoneId = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        SectionEntity unit = section(roadmap, unitId, "Unidad I", 1);
        courseRoadmaps(cohortId, roadmap);
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(unit));
        when(sections.save(any(SectionEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseSectionsReconciliationService.ReconciliationResult result = service.reconcile(cohortId, List.of(
                new CourseSection(unitId, "Unidad I", 0),
                new CourseSection(zoneId, "z", 0, true, unitId)));

        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(result.created()).isEqualTo(1);
        ArgumentCaptor<SectionEntity> created = ArgumentCaptor.forClass(SectionEntity.class);
        verify(sections).save(created.capture());
        assertThat(created.getValue().getCourseSectionId()).isEqualTo(zoneId);
        assertThat(created.getValue().getName()).isEqualTo("z");
        assertThat(created.getValue().getParentSection()).isSameAs(unit);
    }

    private void courseRoadmaps(UUID cohortId, RoadmapEntity... roadmapList) {
        when(roadmaps.findAllByCourseCohortIdAndSectionSourceAndArchivedFalseOrderByIdAsc(cohortId, SectionSource.COURSE))
                .thenReturn(List.of(roadmapList));
    }

    private SectionEntity section(RoadmapEntity roadmap, UUID courseSectionId, String name, int order) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setCourseSectionId(courseSectionId);
        section.setName(name);
        section.setSortOrder(order);
        return section;
    }
}
