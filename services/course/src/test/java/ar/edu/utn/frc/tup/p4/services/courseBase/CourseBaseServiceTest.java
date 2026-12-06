package ar.edu.utn.frc.tup.p4.services.courseBase;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import java.util.concurrent.atomic.AtomicReference;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.CourseBasePageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.mappers.CourseCohortMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseBaseServiceTest {

    private static final UUID ID_1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ID_2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");

    @Mock
    private CourseBaseRepository courseBaseRepository;

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private InstitutionRepository institutionRepository;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Spy
    private CourseCohortMapper courseCohortMapper = new CourseCohortMapper();

    @InjectMocks
    private CourseBaseService courseBaseService;

    @BeforeEach
    void setUp() {
        lenient().when(currentUserProvider.getUserId()).thenReturn(USER_ID);
    }

    @Test
    void createsAnActiveCourseBaseForAnActiveInstitution() {
        Institution institution = institutionWithId(ID_1);
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto()
                .institutionId(ID_1)
                .name("  Programación  ")
                .shortDescription("Resumen corto")
                .longDescription("Descripción completa");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.save(any(CourseBase.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseBaseResponseDto response = createInOrganization(request);

        ArgumentCaptor<CourseBase> courseBaseCaptor = ArgumentCaptor.forClass(CourseBase.class);
        verify(courseBaseRepository).save(courseBaseCaptor.capture());
        CourseBase courseBase = courseBaseCaptor.getValue();
        assertEquals("Programación", courseBase.getName());
        assertEquals("Resumen corto", courseBase.getShortDescription());
        assertEquals("Descripción completa", courseBase.getLongDescription());
        assertTrue(courseBase.isActive());
        assertNotNull(courseBase.getCreatedDatetime());
        assertEquals(USER_ID, courseBase.getCreatedUser());
        assertEquals(USER_ID, courseBase.getLastUpdatedUser());
        assertEquals(ID_1, response.getInstitutionId());
        assertEquals("Programación", response.getName());
        assertEquals("Resumen corto", response.getShortDescription());
        assertEquals("Descripción completa", response.getLongDescription());
        assertNotNull(response.getCreatedAt());
    }

    @Test
    void rejectsCreationWithoutAnOrganizationContext() {
        Institution institution = institutionWithId(ID_1);
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto().institutionId(ID_1).name("Programación");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.create(request));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(courseBaseRepository, never()).save(any(CourseBase.class));
    }

    private CourseBaseResponseDto createInOrganization(CreateCourseBaseRequestDto request) {
        AtomicReference<CourseBaseResponseDto> created = new AtomicReference<>();
        OrganizationScope.withEventOrganization(TestOrganization.ID,
                () -> created.set(courseBaseService.create(request)));
        return created.get();
    }

    @Test
    void rejectsABlankNameWithoutAccessingPersistence() {
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto().institutionId(ID_1).name(" ");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(institutionRepository, courseBaseRepository);
    }

    @Test
    void rejectsAnUnknownOrInactiveInstitution() {
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto().institutionId(ID_1).name("Programación");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(courseBaseRepository);
    }

    @Test
    void rejectsANameAlreadyUsedByAnActiveCourseBaseOfTheInstitution() {
        Institution institution = institutionWithId(ID_1);
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto().institutionId(ID_1).name(" Inglés ");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_1))
                .thenReturn(List.of(TestOrganization.courseBase(institution, "INGLES")));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.create(request));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(NameConflictException.Code.COURSE_BASE_NAME_TAKEN,
                ((NameConflictException) exception).getConflictCode());
        verify(courseBaseRepository, never()).save(any(CourseBase.class));
    }

    @Test
    void rejectsAShortNameAlreadyUsedByAnActiveCourseBaseOfTheInstitution() {
        Institution institution = institutionWithId(ID_1);
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto()
                .institutionId(ID_1).name("Inglés técnico").shortName("ing 1");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_1))
                .thenReturn(List.of(TestOrganization.courseBase(institution, "ING-1", "Inglés", null, null, USER_ID)));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.create(request));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(NameConflictException.Code.COURSE_BASE_SHORT_NAME_TAKEN,
                ((NameConflictException) exception).getConflictCode());
        verify(courseBaseRepository, never()).save(any(CourseBase.class));
    }

    @Test
    void acceptsCourseBasesWithoutShortName() {
        Institution institution = institutionWithId(ID_1);
        CreateCourseBaseRequestDto request = new CreateCourseBaseRequestDto().institutionId(ID_1).name("Francés");
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_1))
                .thenReturn(List.of(TestOrganization.courseBase(institution, "Inglés")));
        when(courseBaseRepository.save(any(CourseBase.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CourseBaseResponseDto response = createInOrganization(request);

        assertEquals("Francés", response.getName());
    }

    @Test
    void findsAnExistingCourseBaseAndReturnsNullWhenItDoesNotExist() {
        Institution institution = institutionWithId(ID_1);
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programación", "Resumen", "Detalle");
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_2)).thenReturn(Optional.empty());

        CourseBaseResponseDto found = courseBaseService.findById(ID_1);

        assertEquals("Programación", found.getName());
        assertEquals(ID_1, found.getInstitutionId());
        assertNull(courseBaseService.findById(ID_2));
    }

    @Test
    void getsAnActiveCourseBaseAndRejectsAnUnknownOne() {
        Institution institution = institutionWithId(ID_1);
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programming", null, null);
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_2)).thenReturn(Optional.empty());

        assertEquals("Programming", courseBaseService.getById(ID_1).getName());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.getById(ID_2));
        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void listsOnlyActiveCourseBasesByDefaultOrderedByNameIgnoringCaseAndAccents() {
        Institution institution = institutionWithId(ID_1);
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_1)).thenReturn(List.of(
                TestOrganization.courseBase(institution, "programación"),
                TestOrganization.courseBase(institution, "Base de datos"),
                TestOrganization.courseBase(institution, "Álgebra")));

        List<CourseBaseResponseDto> result = courseBaseService.findAllByInstitutionId(ID_1, false);

        assertEquals(List.of("Álgebra", "Base de datos", "programación"),
                result.stream().map(CourseBaseResponseDto::getName).toList());
        assertTrue(result.stream().allMatch(CourseBaseResponseDto::getActive));
        verify(courseBaseRepository, never()).findAllByInstitutionId(any());
    }

    @Test
    void listsCourseBasesWithPagination() {
        Institution institution = institutionWithId(ID_1);
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_1)).thenReturn(List.of(
                TestOrganization.courseBase(institution, "programación"),
                TestOrganization.courseBase(institution, "Base de datos"),
                TestOrganization.courseBase(institution, "Álgebra")));

        CourseBasePageResponseDto page0 = courseBaseService.findAllByInstitutionId(ID_1, false, PageRequest.of(0, 2));
        assertEquals(2, page0.getContent().size());
        assertEquals("Álgebra", page0.getContent().get(0).getName());
        assertEquals("Base de datos", page0.getContent().get(1).getName());
        assertEquals(0, page0.getPage());
        assertEquals(2, page0.getSize());
        assertEquals(3L, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());

        CourseBasePageResponseDto page1 = courseBaseService.findAllByInstitutionId(ID_1, false, PageRequest.of(1, 2));
        assertEquals(1, page1.getContent().size());
        assertEquals("programación", page1.getContent().get(0).getName());
        assertEquals(1, page1.getPage());
        assertEquals(2, page1.getSize());
        assertEquals(3L, page1.getTotalElements());
        assertEquals(2, page1.getTotalPages());

        CourseBasePageResponseDto pageOut = courseBaseService.findAllByInstitutionId(ID_1, false, PageRequest.of(5, 2));
        assertTrue(pageOut.getContent().isEmpty());

        CourseBasePageResponseDto hugePage = courseBaseService.findAllByInstitutionId(ID_1, false, PageRequest.of(Integer.MAX_VALUE, 20));
        assertTrue(hugePage.getContent().isEmpty());
        assertEquals(3L, hugePage.getTotalElements());
    }

    @Test
    void listsActiveAndInactiveCourseBasesWhenAskedToIncludeInactiveOnes() {
        Institution institution = institutionWithId(ID_1);
        CourseBase inactive = TestOrganization.courseBase(institution, "Física");
        inactive.deactivate();
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(institution));
        when(courseBaseRepository.findAllByInstitutionId(ID_1))
                .thenReturn(List.of(TestOrganization.courseBase(institution, "Química"), inactive));

        List<CourseBaseResponseDto> result = courseBaseService.findAllByInstitutionId(ID_1, true);

        assertEquals(2, result.size());
        assertEquals("Física", result.get(0).getName());
        assertFalse(result.get(0).getActive());
        assertEquals("Química", result.get(1).getName());
        assertTrue(result.get(1).getActive());
        verify(courseBaseRepository, never()).findAllByInstitutionIdAndActiveTrue(any());
    }

    @Test
    void rejectsListingCourseBasesForAnUnknownOrInactiveInstitution() {
        when(institutionRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> courseBaseService.findAllByInstitutionId(ID_1, true));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verifyNoInteractions(courseBaseRepository);
    }

    @Test
    void updatesTheNamesAndDescriptionsOfAnActiveCourseBaseTrimmingThem() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = courseBaseWithId(ID_1, TestOrganization.courseBase(institution, "PROG", "Programming",
                "Old summary", "Old details", null));
        LocalDateTime before = courseBase.getLastUpdatedDatetime();
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_2))
                .thenReturn(List.of(courseBase, TestOrganization.courseBase(institution, "MAT", "Mathematics", null, null, null)));

        CourseBaseResponseDto response = courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto()
                .shortName("  PROG-2 ")
                .name("  Programming II  ")
                .shortDescription(" New summary ")
                .longDescription(" New details "));

        assertEquals("PROG-2", courseBase.getShortName());
        assertEquals("Programming II", courseBase.getName());
        assertEquals("New summary", courseBase.getShortDescription());
        assertEquals("New details", courseBase.getLongDescription());
        assertEquals(USER_ID, courseBase.getLastUpdatedUser());
        assertFalse(courseBase.getLastUpdatedDatetime().isBefore(before));
        assertEquals(ID_1, response.getId());
        assertEquals(ID_2, response.getInstitutionId());
        assertEquals("PROG-2", response.getShortName());
        assertEquals("Programming II", response.getName());
        assertEquals("New summary", response.getShortDescription());
        assertEquals("New details", response.getLongDescription());
        assertTrue(response.getActive());
    }

    @Test
    void clearsTheOptionalFieldsSentBlankOrLeftOutOnUpdate() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = courseBaseWithId(ID_1, TestOrganization.courseBase(institution, "PROG", "Programming",
                "Summary", "Details", null));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));

        CourseBaseResponseDto response = courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto()
                .name("Programming")
                .shortName("   ")
                .shortDescription(""));

        assertNull(courseBase.getShortName());
        assertNull(courseBase.getShortDescription());
        assertNull(courseBase.getLongDescription());
        assertNull(response.getShortName());
        assertNull(response.getShortDescription());
        assertNull(response.getLongDescription());
    }

    @Test
    void keepsItsOwnNameAndShortNameWhenOnlyTheCaseChanges() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = courseBaseWithId(ID_1,
                TestOrganization.courseBase(institution, "PROG", "Programming", null, null, null));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_2)).thenReturn(List.of(courseBase));

        courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto().name("PROGRAMMING").shortName("prog"));

        assertEquals("PROGRAMMING", courseBase.getName());
        assertEquals("prog", courseBase.getShortName());
    }

    @Test
    void rejectsUpdatingToANameUsedByAnotherActiveCourseBaseAndKeepsTheOldData() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = courseBaseWithId(ID_1, TestOrganization.courseBase(institution, "Programming"));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_2))
                .thenReturn(List.of(courseBase, TestOrganization.courseBase(institution, "Inglés")));

        NameConflictException exception = assertThrows(NameConflictException.class,
                () -> courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto().name("ingles")));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(NameConflictException.Code.COURSE_BASE_NAME_TAKEN, exception.getConflictCode());
        assertEquals("Programming", courseBase.getName());
        assertNull(courseBase.getLastUpdatedUser());
    }

    @Test
    void rejectsUpdatingToAShortNameUsedByAnotherActiveCourseBase() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = courseBaseWithId(ID_1, TestOrganization.courseBase(institution, "Programming"));
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_2)).thenReturn(List.of(
                courseBase, TestOrganization.courseBase(institution, "ING-1", "Inglés", null, null, null)));

        NameConflictException exception = assertThrows(NameConflictException.class,
                () -> courseBaseService.update(ID_1,
                        new UpdateCourseBaseRequestDto().name("Programming").shortName("ing 1")));

        assertEquals(NameConflictException.Code.COURSE_BASE_SHORT_NAME_TAKEN, exception.getConflictCode());
        assertNull(courseBase.getShortName());
    }

    @Test
    void rejectsABlankNameOnUpdateWithoutAccessingPersistence() {
        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto().name("   ")));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(courseBaseRepository);
    }

    @Test
    void rejectsUpdatingAMissingOrInactiveCourseBase() {
        when(courseBaseRepository.findByIdAndActiveTrue(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                () -> courseBaseService.update(ID_1, new UpdateCourseBaseRequestDto().name("Programming")));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verify(courseBaseRepository, never()).findAllByInstitutionIdAndActiveTrue(any());
    }

    @Test
    void softDeletesAnActiveCourseBaseWithoutActiveCohorts() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Programming", null, null);
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));

        courseBaseService.delete(ID_1);

        assertFalse(courseBase.isActive());
        assertNotNull(courseBase.getLastUpdatedDatetime());
        assertEquals(USER_ID, courseBase.getLastUpdatedUser());
        verify(courseCohortRepository).existsByCourseBaseIdAndActiveTrue(ID_1);
    }

    @Test
    void rejectsDeactivatingACourseBaseWithAssociatedActiveCohorts() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Programming", null, null);
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.existsByCourseBaseIdAndActiveTrue(ID_1))
                .thenReturn(true);

        CourseBaseConflictException exception = assertThrows(CourseBaseConflictException.class,
                () -> courseBaseService.delete(ID_1));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(CourseErrorCodeDto.COURSE_BASE_HAS_COHORTS, exception.getConflictCode());
        assertTrue(courseBase.isActive());
        assertNull(courseBase.getLastUpdatedUser());
    }

    @Test
    void rejectsDeletingAnUnknownCourseBase() {
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.delete(ID_1));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void ignoresDeletingAnAlreadyInactiveCourseBase() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Programming", null, null);
        courseBase.deactivate();
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));

        courseBaseService.delete(ID_1);

        assertFalse(courseBase.isActive());
        verifyNoInteractions(courseCohortRepository);
    }

    @Test
    void reactivatesAnInactiveCourseBase() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Programming", null, null);
        courseBase.deactivate();
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));

        courseBaseService.activate(ID_1);

        assertTrue(courseBase.isActive());
        assertNotNull(courseBase.getLastUpdatedDatetime());
        assertEquals(USER_ID, courseBase.getLastUpdatedUser());
    }

    @Test
    void rejectsReactivatingWhenAnotherActiveCourseBaseUsesTheName() {
        Institution institution = institutionWithId(ID_2);
        CourseBase courseBase = TestOrganization.courseBase(institution, "Programming", null, null);
        courseBase.deactivate();
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseBaseRepository.findAllByInstitutionIdAndActiveTrue(ID_2))
                .thenReturn(List.of(TestOrganization.courseBase(institution, "programming")));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.activate(ID_1));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertFalse(courseBase.isActive());
    }

    @Test
    void rejectsActivatingAnUnknownCourseBase() {
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.activate(ID_1));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void ignoresActivatingAnAlreadyActiveCourseBase() {
        CourseBase courseBase = TestOrganization.courseBase(mock(Institution.class), "Programming", null, null);
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));

        courseBaseService.activate(ID_1);

        assertTrue(courseBase.isActive());
    }

    @Test
    void listsTheCoursesOfASubjectInUseFirstAndNewestFirst() {
        CourseBase courseBase = courseBaseWithId(ID_1,
                TestOrganization.courseBase(mock(Institution.class), "Programación IV"));
        CourseCohort archived = cohortOf(courseBase, CohortStatus.ARCHIVED, LocalDate.of(2025, 3, 1));
        CourseCohort draft = cohortOf(courseBase, CohortStatus.DRAFT, LocalDate.of(2027, 3, 1));
        CourseCohort olderActive = cohortOf(courseBase, CohortStatus.ACTIVE, LocalDate.of(2026, 3, 1));
        CourseCohort newerActive = cohortOf(courseBase, CohortStatus.ACTIVE, LocalDate.of(2026, 8, 1));
        newerActive.setSettings(Map.of("displayName", "Comisión 1"));
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(ID_1))
                .thenReturn(List.of(archived, draft, olderActive, newerActive));

        List<CourseCohortItemResponseDto> courses = courseBaseService.findCohorts(ID_1);

        assertEquals(List.of(newerActive.getId(), olderActive.getId(), draft.getId(), archived.getId()),
                courses.stream().map(CourseCohortItemResponseDto::getId).toList());
        CourseCohortItemResponseDto first = courses.getFirst();
        assertEquals("Programación IV", first.getCourseBaseName());
        assertEquals("ACTIVE", first.getStatus().getValue());
        assertEquals(LocalDate.of(2026, 8, 1), first.getStartDate());
        assertTrue(String.valueOf(first.getSettings()).contains("Comisión 1"));
    }

    @Test
    void listsNoCoursesForASubjectWithoutThem() {
        CourseBase courseBase = courseBaseWithId(ID_1,
                TestOrganization.courseBase(mock(Institution.class), "Inglés"));
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(ID_1)).thenReturn(List.of());

        assertTrue(courseBaseService.findCohorts(ID_1).isEmpty());
    }

    @Test
    void listsTheCoursesOfADeactivatedSubjectToo() {
        CourseBase courseBase = courseBaseWithId(ID_1,
                TestOrganization.courseBase(mock(Institution.class), "Inglés"));
        courseBase.deactivate(USER_ID);
        CourseCohort archived = cohortOf(courseBase, CohortStatus.ARCHIVED, LocalDate.of(2024, 3, 1));
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        when(courseCohortRepository.findAllByCourseBaseIdAndActiveTrue(ID_1)).thenReturn(List.of(archived));

        assertEquals(1, courseBaseService.findCohorts(ID_1).size());
    }

    @Test
    void rejectsListingTheCoursesOfAnUnknownSubject() {
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> courseBaseService.findCohorts(ID_1));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        verifyNoInteractions(courseCohortRepository);
    }

    @Test
    void hidesTheCoursesOfASubjectOfAnotherOrganization() {
        CourseBase courseBase = courseBaseWithId(ID_1,
                TestOrganization.courseBase(mock(Institution.class), "Ajena"));
        when(courseBaseRepository.findById(ID_1)).thenReturn(Optional.of(courseBase));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationScope.HEADER, UUID.randomUUID().toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            ResponseStatusException exception = assertThrows(
                    ResponseStatusException.class, () -> courseBaseService.findCohorts(ID_1));

            assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
            verifyNoInteractions(courseCohortRepository);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private CourseCohort cohortOf(CourseBase courseBase, CohortStatus status, LocalDate startDate) {
        CourseCohort cohort = new CourseCohort(courseBase, startDate, startDate.plusMonths(4));
        cohort.setStatus(status);
        ReflectionTestUtils.setField(cohort, "id", UUID.randomUUID());
        return cohort;
    }

    private CourseBase courseBaseWithId(UUID id, CourseBase courseBase) {
        ReflectionTestUtils.setField(courseBase, "id", id);
        return courseBase;
    }

    private Institution institutionWithId(UUID id) {
        Institution institution = mock(Institution.class);
        when(institution.getId()).thenReturn(id);
        return institution;
    }
}
