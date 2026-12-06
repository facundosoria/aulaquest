package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionContentSettingsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.content.CourseMaterialEvents;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionAccessDecision;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CourseSectionServiceTest {

    @Mock
    private CourseSectionRepository courseSectionRepository;

    @Mock
    private SectionAccessPolicy accessPolicy;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private SectionRestrictionEvaluator restrictionEvaluator;

    @Mock
    private CourseContentRepository courseContentRepository;

    @Mock
    private CourseMaterialEvents courseMaterialEvents;

    @InjectMocks
    private CourseSectionService service;

    @BeforeEach
    void allowUnrestrictedSectionsByDefault() {
        when(restrictionEvaluator.evaluate(any(), any()))
                .thenReturn(SectionAccessDecision.granted());
        when(restrictionEvaluator.evaluateEffective(any(), any()))
                .thenReturn(SectionAccessDecision.granted());
    }

    private CourseCohort cohort(UUID cohortId) {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setActive(true);
        return cohort;
    }

    private CourseSection section(UUID id, UUID cohortId, int orderIndex, boolean visible) {
        CourseSection section = new CourseSection(cohort(cohortId), "Section " + orderIndex, null, orderIndex);
        section.setId(id);
        section.setVisible(visible);
        return section;
    }

    private void writable(UUID cohortId, UUID userId) {
        when(accessPolicy.requireActiveCohort(cohortId)).thenReturn(cohort(cohortId));
        when(currentUserProvider.getUserId()).thenReturn(userId);
    }

    @Test
    void appendsRootAfterReorderingSectionsIncludingAChild() {
        UUID cohortId = UUID.randomUUID();
        writable(cohortId, UUID.randomUUID());
        CourseSection a = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
        child.setParentSection(a);
        CourseSection b = section(UUID.randomUUID(), cohortId, 1, true);
        CourseSection c = section(UUID.randomUUID(), cohortId, 2, true);
        List<CourseSection> sections = new ArrayList<>(List.of(a, child, b, c));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenAnswer(invocation -> sections.stream()
                        .sorted(java.util.Comparator.comparingInt(CourseSection::getOrderIndex)).toList());
        service.reorder(cohortId, List.of(a.getId(), child.getId(), b.getId(), c.getId()));

        CourseSection d = service.create(cohortId, new CreateSectionRequestDto().title("D"));
        sections.add(d);
        List<CourseSection> roots = service.listForService(cohortId, PageRequest.of(0, 20)).getContent().stream()
                .filter(section -> section.getParentSection() == null).toList();

        assertEquals(List.of(a, b, c, d), roots);
    }

    @Test
    void insertsRootAtSecondPositionAfterReorderingSectionsIncludingAChild() {
        UUID cohortId = UUID.randomUUID();
        writable(cohortId, UUID.randomUUID());
        CourseSection a = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
        child.setParentSection(a);
        CourseSection b = section(UUID.randomUUID(), cohortId, 1, true);
        CourseSection c = section(UUID.randomUUID(), cohortId, 2, true);
        List<CourseSection> sections = new ArrayList<>(List.of(a, child, b, c));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenAnswer(invocation -> sections.stream()
                        .sorted(java.util.Comparator.comparingInt(CourseSection::getOrderIndex)).toList());
        service.reorder(cohortId, List.of(a.getId(), child.getId(), b.getId(), c.getId()));

        CourseSection d = service.create(cohortId, new CreateSectionRequestDto().title("D").orderIndex(1));
        sections.add(d);
        List<CourseSection> roots = service.listForService(cohortId, PageRequest.of(0, 20)).getContent().stream()
                .filter(section -> section.getParentSection() == null).toList();

        assertEquals(List.of(a, d, b, c), roots);
    }

    @Test
    void createsAHiddenSectionAppendedAtTheEnd() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);
        CourseSection existing0 = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection existing1 = section(UUID.randomUUID(), cohortId, 1, true);
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(existing0, existing1));
        when(courseSectionRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        CourseSection saved = service.create(cohortId, new CreateSectionRequestDto().title("  Unidad 1  "));

        assertEquals("Unidad 1", saved.getTitle());
        assertEquals(2, saved.getOrderIndex());
        assertFalse(saved.isVisible());
        assertTrue(saved.isActive());
        assertEquals(actor, saved.getCreatedUser());
        // Appending at the end leaves the existing sections untouched.
        assertEquals(0, existing0.getOrderIndex());
        assertEquals(1, existing1.getOrderIndex());
    }

    @Test
    void createsASectionAtTheRequestedPositionShiftingLaterSections() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);
        CourseSection existing0 = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection existing1 = section(UUID.randomUUID(), cohortId, 1, true);
        CourseSection existing2 = section(UUID.randomUUID(), cohortId, 2, true);
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(existing0, existing1, existing2));
        when(courseSectionRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        CourseSection saved = service.create(cohortId, new CreateSectionRequestDto()
                .title("Unidad 2").description("  desc  ").orderIndex(2).isVisible(true));

        assertEquals(2, saved.getOrderIndex());
        assertTrue(saved.isVisible());
        assertEquals("desc", saved.getDescription());
        // Sections at the insert index or later move one position down.
        assertEquals(0, existing0.getOrderIndex());
        assertEquals(1, existing1.getOrderIndex());
        assertEquals(3, existing2.getOrderIndex());
    }

    @Test
    void insertingAtAnOccupiedIndexShiftsExistingSectionsKeepingDenseOrder() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);
        CourseSection existing0 = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection existing1 = section(UUID.randomUUID(), cohortId, 1, true);
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(existing0, existing1));
        when(courseSectionRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        CourseSection saved = service.create(cohortId,
                new CreateSectionRequestDto().title("Nueva").orderIndex(0));

        assertEquals(0, saved.getOrderIndex());
        assertEquals(1, existing0.getOrderIndex());
        assertEquals(2, existing1.getOrderIndex());
        verify(courseSectionRepository).saveAll(any());
    }

    @Test
    void clampsOrderIndexGreaterThanCountToTheEnd() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);
        CourseSection existing0 = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection existing1 = section(UUID.randomUUID(), cohortId, 1, true);
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(existing0, existing1));
        when(courseSectionRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        CourseSection saved = service.create(cohortId,
                new CreateSectionRequestDto().title("Al final").orderIndex(5));

        assertEquals(2, saved.getOrderIndex());
        assertEquals(0, existing0.getOrderIndex());
        assertEquals(1, existing1.getOrderIndex());
    }

    @Test
    void rejectsCreationWithBlankTitle() {
        UUID cohortId = UUID.randomUUID();
        writable(cohortId, UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, new CreateSectionRequestDto().title("   ")));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(courseSectionRepository, never()).saveAll(any());
    }

    @Test
    void rejectsCreationWithTooLongTitle() {
        UUID cohortId = UUID.randomUUID();
        writable(cohortId, UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, new CreateSectionRequestDto().title("a".repeat(201))));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void rejectsCreationWithNegativeOrderIndex() {
        UUID cohortId = UUID.randomUUID();
        writable(cohortId, UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, new CreateSectionRequestDto().title("Ok").orderIndex(-1)));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(courseSectionRepository, never()).saveAll(any());
    }

    @Test
    void rejectsCreationWhenCohortDoesNotExist() {
        UUID cohortId = UUID.randomUUID();
        when(accessPolicy.requireActiveCohort(cohortId))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Course Cohort not found"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, new CreateSectionRequestDto().title("Ok")));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void rejectsCreationWithoutWritePermission() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(accessPolicy).assertCanWrite(eq(cohortId), eq(actor));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, new CreateSectionRequestDto().title("Ok")));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(courseSectionRepository, never()).saveAll(any());
    }

    @Test
    void teacherCanReadAHiddenSection() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID teacher = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, false)));
        when(currentUserProvider.getUserId()).thenReturn(teacher);
        when(accessPolicy.isTeacherViewer(cohortId, teacher)).thenReturn(true);

        assertEquals(sectionId, service.getById(sectionId).getId());
    }

    @Test
    void studentCannotReadAHiddenSection() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, false)));
        when(currentUserProvider.getUserId()).thenReturn(student);
        when(accessPolicy.isTeacherViewer(cohortId, student)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, student)).thenReturn(true);
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Course Section not found"))
                .when(restrictionEvaluator).assertEffectivelyAccessible(any(CourseSection.class), eq(student));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getById(sectionId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void studentCanReadAVisibleSection() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, true)));
        when(currentUserProvider.getUserId()).thenReturn(student);
        when(accessPolicy.isTeacherViewer(cohortId, student)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, student)).thenReturn(true);

        assertEquals(sectionId, service.getById(sectionId).getId());
    }

    @Test
    void rejectsReadFromSomebodyUnrelatedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, true)));
        when(currentUserProvider.getUserId()).thenReturn(stranger);
        when(accessPolicy.isTeacherViewer(cohortId, stranger)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, stranger)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getById(sectionId));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void getByIdThrowsNotFoundWhenMissing() {
        UUID sectionId = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getById(sectionId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void teacherListReturnsEveryActiveSection() {
        UUID cohortId = UUID.randomUUID();
        UUID teacher = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        when(currentUserProvider.getUserId()).thenReturn(teacher);
        when(accessPolicy.isTeacherViewer(cohortId, teacher)).thenReturn(true);
        Page<CourseSection> page = new PageImpl<>(List.of(
                section(UUID.randomUUID(), cohortId, 0, false),
                section(UUID.randomUUID(), cohortId, 1, true)));
        when(courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId, pageable)).thenReturn(page);

        assertEquals(2, service.list(cohortId, pageable).getTotalElements());
    }

    @Test
    void studentListReturnsOnlyVisibleSections() {
        UUID cohortId = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        when(currentUserProvider.getUserId()).thenReturn(student);
        when(accessPolicy.isTeacherViewer(cohortId, student)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, student)).thenReturn(true);
        when(courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId)).thenReturn(List.of(
                        section(UUID.randomUUID(), cohortId, 0, false),
                        section(UUID.randomUUID(), cohortId, 1, true),
                        section(UUID.randomUUID(), cohortId, 2, true)));

        Page<CourseSection> result = service.list(cohortId, pageable);
        assertEquals(2, result.getTotalElements());
        assertTrue(result.getContent().stream().allMatch(CourseSection::isVisible));
    }

    @Test
    void rejectsListFromSomebodyUnrelatedToTheCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(stranger);
        when(accessPolicy.isTeacherViewer(cohortId, stranger)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, stranger)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.list(cohortId, PageRequest.of(0, 10)));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void listForServiceReturnsActiveSectionsIncludingHidden() {
        UUID cohortId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        when(courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId)).thenReturn(List.of(
                        section(UUID.randomUUID(), cohortId, 0, false),
                        section(UUID.randomUUID(), cohortId, 1, true)));

        Page<CourseSection> result = service.listForService(cohortId, pageable);
        assertEquals(2, result.getTotalElements());
        assertEquals(2, result.getContent().size());
        assertFalse(result.getContent().get(0).isVisible());
        assertTrue(result.getContent().get(1).isVisible());
    }

    @Test
    void updatesTitleDescriptionAndVisibility() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, false)));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseSectionRepository.save(any(CourseSection.class))).thenAnswer(i -> i.getArgument(0));

        CourseSection updated = service.update(sectionId,
                new UpdateSectionRequestDto().title("Nuevo").description("d").isVisible(true));

        assertEquals("Nuevo", updated.getTitle());
        assertEquals("d", updated.getDescription());
        assertTrue(updated.isVisible());
        assertEquals(actor, updated.getLastUpdatedUser());
    }

    @Test
    void rejectsUpdateWithInvalidTitleWithoutMutating() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection existing = section(sectionId, cohortId, 0, true);
        existing.setTitle("Original");
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(existing));
        when(currentUserProvider.getUserId()).thenReturn(actor);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(sectionId, new UpdateSectionRequestDto().title("  ")));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Original", existing.getTitle());
        verify(courseSectionRepository, never()).save(any());
    }

    @Test
    void rejectsUpdateWithoutWritePermission() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId))
                .thenReturn(Optional.of(section(sectionId, cohortId, 0, true)));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(accessPolicy).assertCanWrite(eq(cohortId), eq(actor));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.update(sectionId, new UpdateSectionRequestDto().title("Nuevo")));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void deleteAppliesLogicalDeletePreservingTheEntity() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection existing = section(sectionId, cohortId, 0, true);
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(existing));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseSectionRepository.save(any(CourseSection.class))).thenAnswer(i -> i.getArgument(0));

        service.delete(sectionId);

        assertFalse(existing.isActive());
        assertEquals(actor, existing.getLastUpdatedUser());
        verify(courseSectionRepository).saveAll(List.of(existing));
    }

    @Test
    void deleteCascadesToEverySubsectionNestedUpToFiveLevels() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection root = section(UUID.randomUUID(), cohortId, 0, true);
        List<CourseSection> chain = new ArrayList<>(List.of(root));
        for (int level = 1; level <= 5; level++) {
            CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
            child.setParentSection(chain.get(level - 1));
            chain.add(child);
        }
        CourseSection otherUnit = section(UUID.randomUUID(), cohortId, 1, true);
        CourseSection otherChild = section(UUID.randomUUID(), cohortId, 0, true);
        otherChild.setParentSection(otherUnit);
        List<CourseSection> cohortSections = new ArrayList<>(chain);
        cohortSections.add(otherUnit);
        cohortSections.add(otherChild);
        when(courseSectionRepository.findByIdAndActiveTrue(root.getId())).thenReturn(Optional.of(root));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(cohortSections);
        when(currentUserProvider.getUserId()).thenReturn(actor);

        service.delete(root.getId());

        chain.forEach(removed -> assertFalse(removed.isActive()));
        chain.forEach(removed -> assertEquals(actor, removed.getLastUpdatedUser()));
        assertTrue(otherUnit.isActive());
        assertTrue(otherChild.isActive());
        verify(courseSectionRepository).saveAll(chain);
    }

    @Test
    void deletingASubsectionKeepsItsParentAndSiblingsActive() {
        UUID cohortId = UUID.randomUUID();
        CourseSection parent = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection target = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection nested = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection sibling = section(UUID.randomUUID(), cohortId, 1, true);
        target.setParentSection(parent);
        nested.setParentSection(target);
        sibling.setParentSection(parent);
        when(courseSectionRepository.findByIdAndActiveTrue(target.getId())).thenReturn(Optional.of(target));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(parent, target, nested, sibling));
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());

        service.delete(target.getId());

        assertFalse(target.isActive());
        assertFalse(nested.isActive());
        assertTrue(parent.isActive());
        assertTrue(sibling.isActive());
        verify(courseSectionRepository).saveAll(List.of(target, nested));
    }

    @Test
    void deleteThrowsNotFoundWhenMissing() {
        UUID sectionId = UUID.randomUUID();
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.empty());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.delete(sectionId));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, ((CourseException) ex).getCode());
    }

    @Test
    void deleteRetiresAnnouncedMaterialsAcrossSectionAndSubsections() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection root = section(UUID.randomUUID(), cohortId, 0, true);
        CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
        child.setParentSection(root);

        CourseCohort cohort = cohort(cohortId);
        CourseContent rootContent1 = readyContent(cohort, root);
        CourseContent rootContent2 = readyContent(cohort, root);
        CourseContent childContent = readyContent(cohort, child);

        when(courseSectionRepository.findByIdAndActiveTrue(root.getId())).thenReturn(Optional.of(root));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(root, child));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseContentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(
                eq(List.of(root.getId(), child.getId()))))
                .thenReturn(List.of(rootContent1, rootContent2, childContent));

        service.delete(root.getId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<UUID>> queriedSectionsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(courseContentRepository).findByCourseSectionIdInOrderByCreatedDatetimeAsc(queriedSectionsCaptor.capture());
        assertEquals(List.of(root.getId(), child.getId()), queriedSectionsCaptor.getValue());

        verify(courseMaterialEvents).retired(rootContent1, actor);
        verify(courseMaterialEvents).retired(rootContent2, actor);
        verify(courseMaterialEvents).retired(childContent, actor);
        verify(courseMaterialEvents, times(3)).retired(any(), eq(actor));
    }

    @Test
    void deleteDoesNotRetireMaterialsWhenSectionHasNone() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection existing = section(sectionId, cohortId, 0, true);
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(existing));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseContentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(eq(List.of(sectionId))))
                .thenReturn(List.of());

        service.delete(sectionId);

        verify(courseMaterialEvents, never()).retired(any(), any());
    }

    @Test
    void deleteDoesNotRetirePendingOrUnannouncedMaterials() {
        UUID cohortId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection existing = section(sectionId, cohortId, 0, true);
        CourseCohort cohort = cohort(cohortId);

        CourseContent pendingContent = CourseContent.pendingFile(cohort, existing, "Pending",
                new StoredFileInfo("k", "a.pdf", "application/pdf", 10L), actor);
        ReflectionTestUtils.setField(pendingContent, "id", UUID.randomUUID());

        CourseContent stoppedAnnouncingContent = readyContent(cohort, existing);
        stoppedAnnouncingContent.stopAnnouncing();

        CourseContent nonIndexableContent = CourseContent.readyFile(cohort, existing, "Binary",
                new StoredFileInfo("k", "archive.zip", "application/zip", 10L), "sha", actor);
        ReflectionTestUtils.setField(nonIndexableContent, "id", UUID.randomUUID());

        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(existing));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseContentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(eq(List.of(sectionId))))
                .thenReturn(List.of(pendingContent, stoppedAnnouncingContent, nonIndexableContent));

        service.delete(sectionId);

        verify(courseMaterialEvents, never()).retired(any(), any());
    }

    private CourseContent readyContent(CourseCohort cohort, CourseSection section) {
        CourseContent content = CourseContent.readyFile(cohort, section, "Apunte",
                new StoredFileInfo("k", "a.pdf", "application/pdf", 10L), "sha", UUID.randomUUID());
        ReflectionTestUtils.setField(content, "id", UUID.randomUUID());
        return content;
    }

    @Test
    void reorderAssignsPositionsForTheCompleteSet() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(section(a, cohortId, 0, true),
                        section(b, cohortId, 1, true), section(c, cohortId, 2, true)));
        when(courseSectionRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        List<CourseSection> reordered = service.reorder(cohortId, List.of(c, a, b));

        assertEquals(c, reordered.get(0).getId());
        assertEquals(0, reordered.get(0).getOrderIndex());
        assertEquals(a, reordered.get(1).getId());
        assertEquals(1, reordered.get(1).getOrderIndex());
        assertEquals(2, reordered.get(2).getOrderIndex());
    }

    @Test
    void reorderRejectsDuplicateIds() {
        UUID cohortId = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.reorder(cohortId, List.of(a, a)));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_ORDER_INVALID, ((CourseException) ex).getCode());
        verify(courseSectionRepository, never()).saveAll(any());
    }

    @Test
    void reorderRejectsForeignOrMissingIdsWithoutWriting() {
        UUID cohortId = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID foreign = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(section(a, cohortId, 0, true), section(b, cohortId, 1, true)));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.reorder(cohortId, List.of(a, foreign)));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(courseSectionRepository, never()).saveAll(any());
    }

    @Test
    void reorderRejectsEmptyPayload() {
        UUID cohortId = UUID.randomUUID();
        when(currentUserProvider.getUserId()).thenReturn(UUID.randomUUID());

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.reorder(cohortId, List.of()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_ORDER_INVALID, ((CourseException) ex).getCode());
    }

    @Test
    void activeActivityCountsMapsRowsAndDefaultsToEmpty() {
        assertTrue(service.activeActivityCounts(List.of()).isEmpty());

        UUID sectionId = UUID.randomUUID();
        when(courseSectionRepository.countActiveActivitiesBySectionIds(any()))
                .thenReturn(List.<Object[]>of(new Object[]{sectionId.toString(), 3L}));

        Map<UUID, Long> counts = service.activeActivityCounts(List.of(sectionId));
        assertEquals(3L, counts.get(sectionId));
    }

    @Test
    void accessStateForCurrentUserThrowsForbiddenWhenNeitherTeacherNorStudent() {
        UUID cohortId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CourseSection sec = section(UUID.randomUUID(), cohortId, 0, true);
        when(currentUserProvider.getUserId()).thenReturn(userId);
        when(accessPolicy.isTeacherViewer(cohortId, userId)).thenReturn(false);
        when(accessPolicy.isStudentViewer(cohortId, userId)).thenReturn(false);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.accessStateForCurrentUser(sec));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void writeSettingsValidatesIfMatchHeader() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        writable(cohortId, actor);

        // Missing / blank If-Match
        ResponseStatusException ex1 = assertThrows(ResponseStatusException.class,
                () -> service.writeSettings(sectionId, null, null, false));
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, ex1.getStatusCode());

        ResponseStatusException ex2 = assertThrows(ResponseStatusException.class,
                () -> service.writeSettings(sectionId, null, "   ", false));
        assertEquals(HttpStatus.PRECONDITION_REQUIRED, ex2.getStatusCode());

        // Malformed If-Match
        ResponseStatusException ex3 = assertThrows(ResponseStatusException.class,
                () -> service.writeSettings(sectionId, null, "abc", false));
        assertEquals(HttpStatus.BAD_REQUEST, ex3.getStatusCode());

        // Conflict If-Match
        ResponseStatusException ex4 = assertThrows(ResponseStatusException.class,
                () -> service.writeSettings(sectionId, null, "\"999\"", false));
        assertEquals(HttpStatus.CONFLICT, ex4.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_SECTION_CONCURRENT_MODIFICATION, ((CourseException) ex4).getCode());
    }

    @Test
    void writeSettingsSavesSuccessfullyWhenIfMatchMatches() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        CourseSection updated = service.writeSettings(sectionId, new ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto(), "\"0\"", false);
        assertEquals(sec, updated);
        verify(courseSectionRepository).saveAndFlush(sec);
    }

    @Test
    void createRejectsParentSectionFromDifferentCohort() {
        UUID cohortId = UUID.randomUUID();
        UUID otherCohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);

        UUID parentId = UUID.randomUUID();
        CourseSection parentFromOther = section(parentId, otherCohortId, 0, true);
        when(courseSectionRepository.findByIdAndActiveTrue(parentId)).thenReturn(Optional.of(parentFromOther));

        CreateSectionRequestDto req = new CreateSectionRequestDto()
                .title("Sub")
                .parentSectionId(parentId);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, req));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
    }

    @Test
    void createAllowsSubsectionsUpToFiveNestingLevels() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);

        // Chain of 4 ancestors: level 0 (root) -> level 1 -> level 2 -> level 3 -> level 4 (parent)
        CourseSection current = section(UUID.randomUUID(), cohortId, 0, true);
        for (int i = 1; i <= 4; i++) {
            CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
            child.setParentSection(current);
            current = child;
        }
        UUID parentId = current.getId();
        when(courseSectionRepository.findByIdAndActiveTrue(parentId)).thenReturn(Optional.of(current));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of());

        CreateSectionRequestDto req = new CreateSectionRequestDto()
                .title("Level 5 Subsection")
                .parentSectionId(parentId);

        CourseSection created = service.create(cohortId, req);
        assertNotNull(created);
        assertEquals(current, created.getParentSection());
    }

    @Test
    void createRejectsSubsectionBeyondFiveLevels() {
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        writable(cohortId, actor);

        // Chain of 5 ancestors: level 0 (root) -> level 1 -> level 2 -> level 3 -> level 4 -> level 5 (parent)
        CourseSection current = section(UUID.randomUUID(), cohortId, 0, true);
        for (int i = 1; i <= 5; i++) {
            CourseSection child = section(UUID.randomUUID(), cohortId, 0, true);
            child.setParentSection(current);
            current = child;
        }
        UUID parentId = current.getId();
        when(courseSectionRepository.findByIdAndActiveTrue(parentId)).thenReturn(Optional.of(current));

        CreateSectionRequestDto req = new CreateSectionRequestDto()
                .title("Level 6 Subsection")
                .parentSectionId(parentId);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.create(cohortId, req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("Subsections can only be nested up to 5 levels", ex.getReason());
    }

    @Test
    void writeSettingsPublishesEventWhenContentAdded() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "")));
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        SectionSettingsRequestDto request = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().format(SectionContentSettingsDto.FormatEnum.HTML).html("<h2>Nueva teoria</h2>"));

        service.writeSettings(sectionId, request, "\"0\"", false);

        verify(courseMaterialEvents).publish(any());
        verify(courseMaterialEvents, never()).replaced(any(), any());
        verify(courseMaterialEvents, never()).retire(any());
    }

    @Test
    void writeSettingsReplacesEventWhenContentModified() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setRevision(1);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "<p>Texto viejo</p>")));
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        SectionSettingsRequestDto request = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().format(SectionContentSettingsDto.FormatEnum.HTML).html("<p>Texto nuevo</p>"));

        service.writeSettings(sectionId, request, "\"1\"", false);

        verify(courseMaterialEvents).replaced(any(), any());
    }

    @Test
    void writeSettingsRetiresEventWhenContentEmptied() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setRevision(1);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "<p>Texto viejo</p>")));
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        SectionSettingsRequestDto request = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().format(SectionContentSettingsDto.FormatEnum.HTML).html(""));

        service.writeSettings(sectionId, request, "\"1\"", false);

        verify(courseMaterialEvents).retire(any());
        verify(courseMaterialEvents, never()).replaced(any(), any());
    }

    @Test
    void writeSettingsDoesNotPublishWhenNoTheoreticalText() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "")));
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        SectionSettingsRequestDto request = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().format(SectionContentSettingsDto.FormatEnum.HTML).html("   <p></p>   "));

        service.writeSettings(sectionId, request, "\"0\"", false);

        verify(courseMaterialEvents, never()).publish(any());
        verify(courseMaterialEvents, never()).retire(any());
        verify(courseMaterialEvents, never()).replaced(any(), any());
    }

    @Test
    void writeSettingsDoesNotPublishWhenContentUnchanged() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setRevision(1);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "<p>Mismo texto</p>")));
        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        writable(cohortId, actor);

        SectionSettingsRequestDto request = new SectionSettingsRequestDto()
                .content(new SectionContentSettingsDto().format(SectionContentSettingsDto.FormatEnum.HTML).html("<p>Mismo texto</p>"));

        service.writeSettings(sectionId, request, "\"1\"", false);

        verify(courseMaterialEvents, never()).publish(any());
        verify(courseMaterialEvents, never()).retire(any());
        verify(courseMaterialEvents, never()).replaced(any(), any());
    }

    @Test
    void deleteSectionRetiresTheoreticalSection() {
        UUID sectionId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        CourseSection sec = section(sectionId, cohortId, 0, true);
        sec.setRevision(2);
        sec.setSettings(Map.of("schemaVersion", 1, "content", Map.of("format", "HTML", "html", "<h3>Teoria</h3>")));

        when(courseSectionRepository.findByIdAndActiveTrue(sectionId)).thenReturn(Optional.of(sec));
        when(courseSectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId))
                .thenReturn(List.of(sec));
        writable(cohortId, actor);

        service.delete(sectionId);

        verify(courseMaterialEvents).retire(any());
    }
}
