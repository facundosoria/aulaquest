package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupProgressView;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.StudentRow;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-45 (T-45.2 y T-45.4): avance de los alumnos de una comisión para el
 * profesor. Unitario con Mockito sobre la foto real de la cohorte
 * ({@link CohortGroupContext}), que es la que resuelve qué unidades ve cada
 * alumno, y sobre los roadmaps COURSE que la comisión ve (HU-61).
 */
@ExtendWith(MockitoExtension.class)
class GroupProgressServiceTest {

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    /** Comisiones de la cohorte (Courses). */
    @Mock
    private CourseGroupsClient groups;

    /** Foto de comisiones y restricciones. */
    @Mock
    private GroupUnitsService groupUnits;

    /** Matrículas con la XP de la cohorte. */
    @Mock
    private StudentCourseRepository studentCourses;

    /** Nodos por unidad. */
    @Mock
    private NodeRepository nodes;

    /** Nodos superados. */
    @Mock
    private CompletedNodeRepository completedNodes;

    /** Contenidos leídos. */
    @Mock
    private ContentReadingRepository readings;

    /** Roadmaps vigentes de la cohorte. */
    @Mock
    private RoadmapRepository roadmaps;

    /** Visibilidad de cada roadmap para la comisión. */
    @Mock
    private RoadmapVisibilityService visibility;

    /** Servicio bajo prueba. */
    @InjectMocks
    private GroupProgressService service;

    private final UUID cohort = UUID.randomUUID();

    private final RoadmapEntity primaryRoadmap = roadmap(true);

    private final UUID ana = UUID.randomUUID();

    private final UUID beto = UUID.randomUUID();

    private final UUID caro = UUID.randomUUID();

    /** Unidad solo de 2W1: 4 nodos. */
    private final Section unitOf2w1 = unit("Unidad 2W1", 1);

    /** Unidad solo de 2W2: 3 nodos. */
    private final Section unitOf2w2 = unit("Unidad 2W2", 2);

    /** Unidad visible en 2W1 o 2W2: 5 nodos. */
    private final Section unitOfBoth = unit("Unidad de las dos", 3);

    /** Unidad sin restricción: 2 nodos. */
    private final Section commonUnit = unit("Unidad común", 4);

    /** Matrículas activas de la cohorte. */
    private final List<StudentCourseEntity> enrollments = new ArrayList<>();

    /** Nodos superados: filas [alumno, unidad, cantidad]. */
    private final List<Object[]> completedRows = new ArrayList<>();

    /** Contenidos leídos: filas [alumno, unidad, cantidad]. */
    private final List<Object[]> readingRows = new ArrayList<>();

    @Test
    @DisplayName("lista a los alumnos de la comisión con su XP de cohorte y su avance")
    void listsTheStudentsOfTheGroup() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1), beto, List.of(GROUP_2W1), caro, List.of(GROUP_2W2)));
        enrolled(ana, 900);
        enrolled(beto, 400);
        completed(ana, unitOf2w1, 3);
        completed(ana, commonUnit, 2);
        completed(beto, unitOf2w1, 1);

        GroupProgressView view = service.progressOf(cohort, GROUP_2W1.id());

        assertThat(view.group().name()).isEqualTo("2W1");
        assertThat(view.totalStudents()).isEqualTo(2);
        assertThat(view.students()).containsExactly(
                new StudentRow(ana, 900, 5, 11), new StudentRow(beto, 400, 1, 11));
    }

    @Test
    @DisplayName("un contenido leído y un desafío superado completan la unidad")
    void contentReadingCountsAsProgress() {
        assertThat(progressOfSingleUnit(2, 1, 1)).isEqualTo(new StudentRow(ana, 900, 2, 2));
    }

    @Test
    @DisplayName("la lectura de contenido suma en forma parcial al avance de la unidad")
    void contentReadingAddsPartialProgress() {
        assertThat(progressOfSingleUnit(4, 1, 1)).isEqualTo(new StudentRow(ana, 900, 2, 4));
    }

    @Test
    @DisplayName("una unidad oculta, o con un ancestro oculto, no aporta al avance de la comisión")
    void hiddenUnitsDoNotContribute() {
        Section hiddenRoot = Section.builder().id(UUID.randomUUID()).name("Raíz oculta").sortOrder(5)
                .courseSectionId(UUID.randomUUID()).visible(false).nodes(List.of()).build();
        Section hiddenParent = Section.builder().id(UUID.randomUUID()).name("Padre oculto").sortOrder(6)
                .courseSectionId(UUID.randomUUID()).visible(false).nodes(List.of()).build();
        Section visibleChild = Section.builder().id(UUID.randomUUID()).name("Zona visible").sortOrder(7)
                .courseSectionId(UUID.randomUUID()).parentSectionId(hiddenParent.getId())
                .visible(true).nodes(List.of()).build();
        Section visibleUnit = Section.builder().id(UUID.randomUUID()).name("Unidad visible").sortOrder(8)
                .courseSectionId(UUID.randomUUID()).visible(true).nodes(List.of()).build();
        Map<UUID, SectionGroupRestriction> restrictions = new HashMap<>();
        List.of(hiddenRoot, hiddenParent, visibleChild, visibleUnit)
                .forEach(section -> restrictions.put(section.getCourseSectionId(), SectionGroupRestriction.NONE));
        Map<UUID, List<CourseGroup>> groupsByStudent = Map.of(ana, List.of(GROUP_2W1));
        stubPrimaryContext(new CohortGroupContext(
                List.of(hiddenRoot, hiddenParent, visibleChild, visibleUnit), groupsByStudent, restrictions),
                List.of(new Object[] {hiddenRoot.getId(), 4L}, new Object[] {hiddenParent.getId(), 1L},
                        new Object[] {visibleChild.getId(), 5L}, new Object[] {visibleUnit.getId(), 3L}));
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        enrolled(ana, 900);
        completed(ana, visibleUnit, 1);
        completed(ana, hiddenRoot, 2);
        completed(ana, visibleChild, 3);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(List.of());

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 900, 1, 3));
    }

    @Test
    @DisplayName("lo superado en unidades de otra comisión no cuenta en esta")
    void progressOfAnotherGroupDoesNotCount() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1, GROUP_2W2)));
        enrolled(ana, 900);
        completed(ana, unitOf2w1, 4);
        completed(ana, unitOf2w2, 3);

        StudentRow in2w2 = service.progressOf(cohort, GROUP_2W2.id()).students().get(0);

        assertThat(in2w2.completedNodes()).isEqualTo(3);
        assertThat(in2w2.xpTotal()).isEqualTo(900);
    }

    @Test
    @DisplayName("las condiciones GROUP se combinan con OR al calcular el total de unidades")
    void totalNodesMayDifferInsideAGroup() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1, GROUP_2W2), beto, List.of(GROUP_2W1)));
        enrolled(ana, 900);
        enrolled(beto, 400);

        List<StudentRow> rows = service.progressOf(cohort, GROUP_2W1.id()).students();

        assertThat(rows.get(0)).isEqualTo(new StudentRow(ana, 900, 0, 11));
        assertThat(rows.get(1)).isEqualTo(new StudentRow(beto, 400, 0, 11));
    }

    @Test
    @DisplayName("T-45.4: al quitar a un alumno de la comisión, su avance ya no lo incluye")
    void aStudentRemovedFromTheGroupIsNoLongerListed() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1, GROUP_2W2), beto, List.of(GROUP_2W1)));
        enrolled(ana, 900);
        enrolled(beto, 400);
        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students()).extracting(StudentRow::studentId)
                .containsExactly(ana, beto);

        cohortWith(Map.of(ana, List.of(GROUP_2W2), beto, List.of(GROUP_2W1)));

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students()).extracting(StudentRow::studentId)
                .containsExactly(beto);
        assertThat(service.progressOf(cohort, GROUP_2W2.id()).students())
                .containsExactly(new StudentRow(ana, 900, 0, 10));
    }

    @Test
    @DisplayName("pagina el roster después de ordenarlo y devuelve los totales para el paginador")
    void pagesTheRosterAfterSorting() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1), beto, List.of(GROUP_2W1),
                caro, List.of(GROUP_2W1)));
        enrolled(ana, 900);
        enrolled(beto, 400);
        enrolled(caro, 100);

        GroupProgressView first = service.progressOf(cohort, GROUP_2W1.id(), 0, 2);

        assertThat(first.totalStudents()).isEqualTo(3);
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(2);
        assertThat(first.students()).extracting(StudentRow::studentId).containsExactly(ana, beto);

        GroupProgressView second = service.progressOf(cohort, GROUP_2W1.id(), 1, 2);

        assertThat(second.students()).extracting(StudentRow::studentId).containsExactly(caro);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    @Test
    @DisplayName("los agregados de la comisión salen de todo el roster, con o sin paginar")
    void aggregatesCoverTheWholeGroupNotThePage() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1), beto, List.of(GROUP_2W1), caro, List.of(GROUP_2W1)));
        enrolled(ana, 900);
        enrolled(beto, 400);
        enrolled(caro, 100);
        completed(ana, unitOf2w1, 3);
        completed(ana, commonUnit, 2);
        completed(beto, unitOf2w1, 1);

        GroupProgressView whole = service.progressOf(cohort, GROUP_2W1.id());
        GroupProgressView firstPage = service.progressOf(cohort, GROUP_2W1.id(), 0, 1);

        // Ana 5/11, Beto 1/11, Caro 0/11: promedio (5 + 1 + 0) / 11 / 3 = 18 %; XP (900 + 400 + 100) / 3 = 467.
        assertThat(whole.averageProgress()).isEqualTo(18);
        assertThat(whole.averageXp()).isEqualTo(467);
        assertThat(whole.studentsWithoutProgress()).isEqualTo(1);
        assertThat(firstPage.students()).hasSize(1);
        assertThat(firstPage.averageProgress()).isEqualTo(whole.averageProgress());
        assertThat(firstPage.averageXp()).isEqualTo(whole.averageXp());
        assertThat(firstPage.studentsWithoutProgress()).isEqualTo(whole.studentsWithoutProgress());
    }

    @Test
    @DisplayName("un alumno sin nodos visibles queda fuera del promedio pero cuenta sin progreso")
    void aStudentWithoutVisibleNodesIsExcludedFromAverageAndCountedWithoutProgress() {
        CohortGroupContext context = new CohortGroupContext(List.of(),
                Map.of(ana, List.of(GROUP_2W1)), Map.of());
        stubPrimaryContext(context, List.of());
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        enrolled(ana, 300);

        GroupProgressView view = service.progressOf(cohort, GROUP_2W1.id());

        assertThat(view.students()).containsExactly(new StudentRow(ana, 300, 0, 0));
        assertThat(view.averageProgress()).isZero();
        assertThat(view.studentsWithoutProgress()).isEqualTo(1);
    }

    @Test
    @DisplayName("una comisión sin alumnos tiene los agregados en cero")
    void anEmptyGroupHasZeroAggregates() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));

        GroupProgressView view = service.progressOf(cohort, GROUP_2W2.id());

        assertThat(view.averageProgress()).isZero();
        assertThat(view.averageXp()).isZero();
        assertThat(view.studentsWithoutProgress()).isZero();
    }

    @Test
    @DisplayName("sin size devuelve el roster completo, sin metadatos de paginación")
    void withoutSizeReturnsTheWholeRoster() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1), beto, List.of(GROUP_2W1)));
        enrolled(ana, 900);
        enrolled(beto, 400);

        GroupProgressView all = service.progressOf(cohort, GROUP_2W1.id());

        assertThat(all.students()).extracting(StudentRow::studentId).containsExactly(ana, beto);
        assertThat(all.page()).isNull();
        assertThat(all.size()).isNull();
        assertThat(all.totalElements()).isNull();
        assertThat(all.totalPages()).isNull();
    }

    @Test
    @DisplayName("una página gigante no desborda el offset y devuelve la lista vacía")
    void aHugePageDoesNotOverflowTheOffset() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));
        enrolled(ana, 900);

        GroupProgressView view = service.progressOf(cohort, GROUP_2W1.id(), Integer.MAX_VALUE, 200);

        assertThat(view.students()).isEmpty();
        assertThat(view.page()).isEqualTo(Integer.MAX_VALUE);
        assertThat(view.totalElements()).isEqualTo(1);
        assertThat(view.totalPages()).isEqualTo(1);
    }

    @Test
    @DisplayName("una página más allá del final devuelve la lista vacía pero conserva los totales")
    void aPageBeyondTheEndIsEmptyButKeepsTheTotals() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));
        enrolled(ana, 900);

        GroupProgressView view = service.progressOf(cohort, GROUP_2W1.id(), 9, 20);

        assertThat(view.students()).isEmpty();
        assertThat(view.page()).isEqualTo(9);
        assertThat(view.totalElements()).isEqualTo(1);
        assertThat(view.totalPages()).isEqualTo(1);
    }

    @Test
    @DisplayName("un alumno de la comisión sin matrícula activa en Roadmap aparece con XP y avance en cero")
    void aMemberWithoutEnrollmentHasNoProgress() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 0, 0, 11));
    }

    @Test
    @DisplayName("una comisión sin alumnos responde la lista vacía")
    void aGroupWithoutStudentsIsEmpty() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));

        GroupProgressView view = service.progressOf(cohort, GROUP_2W2.id());

        assertThat(view.totalStudents()).isZero();
        assertThat(view.students()).isEmpty();
    }

    @Test
    @DisplayName("a igual XP el orden es estable, por alumno")
    void tiesAreOrderedByStudent() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1), beto, List.of(GROUP_2W1)));
        enrolled(ana, 500);
        enrolled(beto, 500);

        List<UUID> order = service.progressOf(cohort, GROUP_2W1.id()).students().stream()
                .map(StudentRow::studentId).toList();

        assertThat(order).isSorted().containsExactlyInAnyOrder(ana, beto);
    }

    @Test
    @DisplayName("una comisión que no es de la cohorte responde 404")
    void aGroupOfAnotherCohortIsNotFound() {
        cohortWith(Map.of(ana, List.of(GROUP_2W1)));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.progressOf(cohort, UUID.randomUUID()))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.group.not-found");
                });
    }

    @Test
    @DisplayName("si Courses no responde, el error se propaga: nunca una lista vacía")
    void coursesDownIsNotAnEmptyGroup() {
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(true);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(groupUnits.contextOf(RoadmapRef.of(primaryRoadmap)))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("Courses caído")));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> service.progressOf(cohort, GROUP_2W1.id()))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("si la cohorte no tiene roadmaps, responde 404 como antes")
    void aCohortWithoutRoadmapsIsNotFound() {
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.progressOf(cohort, GROUP_2W1.id()))
                .satisfies(e -> assertThat(e.getDetailMessageCode()).isEqualTo("error.roadmap.not-found"));
    }

    @Test
    @DisplayName("una comisión que solo ve un roadmap secundario mide sus unidades")
    void aGroupThatSeesOnlyASecondaryRoadmapUsesIt() {
        RoadmapEntity secondary = roadmap(false);
        Section secondaryUnit = unit("Unidad secundaria", 1);
        CohortGroupContext secondaryContext = new CohortGroupContext(List.of(secondaryUnit),
                Map.of(ana, List.of(GROUP_2W2)), Map.of(secondaryUnit.getCourseSectionId(),
                        SectionGroupRestriction.NONE));
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap, secondary));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W2.id())).thenReturn(false);
        when(visibility.visibleToGroup(secondary, GROUP_2W2.id())).thenReturn(true);
        when(groupUnits.contextOf(RoadmapRef.of(secondary))).thenReturn(secondaryContext);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1, GROUP_2W2));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        when(nodes.countAvailableBySectionInRoadmaps(List.of(secondary.getId())))
                .thenReturn(List.<Object[]>of(new Object[] {secondaryUnit.getId(), 3L}));
        enrolled(ana, 500);
        completed(ana, secondaryUnit, 2);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);

        assertThat(service.progressOf(cohort, GROUP_2W2.id()).students())
                .containsExactly(new StudentRow(ana, 500, 2, 3));
    }

    @Test
    @DisplayName("si la comisión ve el principal y un secundario, suma las unidades de ambos")
    void aGroupThatSeesBothRoadmapsAddsTheirUnits() {
        RoadmapEntity secondary = roadmap(false);
        Section secondaryUnit = unit("Unidad secundaria", 1);
        CohortGroupContext primaryContext = new CohortGroupContext(List.of(unitOf2w1),
                Map.of(ana, List.of(GROUP_2W1)), Map.of(unitOf2w1.getCourseSectionId(),
                        SectionGroupRestriction.NONE));
        CohortGroupContext secondaryContext = new CohortGroupContext(List.of(secondaryUnit),
                Map.of(ana, List.of(GROUP_2W1)), Map.of(secondaryUnit.getCourseSectionId(),
                        SectionGroupRestriction.NONE));
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap, secondary));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(true);
        when(visibility.visibleToGroup(secondary, GROUP_2W1.id())).thenReturn(true);
        when(groupUnits.contextOf(RoadmapRef.of(primaryRoadmap))).thenReturn(primaryContext);
        when(groupUnits.contextOf(RoadmapRef.of(secondary))).thenReturn(secondaryContext);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        when(nodes.countAvailableBySectionInRoadmaps(List.of(primaryRoadmap.getId(), secondary.getId())))
                .thenReturn(List.of(new Object[] {unitOf2w1.getId(), 4L},
                        new Object[] {secondaryUnit.getId(), 3L}));
        enrolled(ana, 700);
        completed(ana, unitOf2w1, 2);
        completed(ana, secondaryUnit, 1);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 700, 3, 7));
    }

    @Test
    @DisplayName("una comisión que no ve ningún roadmap queda vacía, sin totales")
    void aGroupThatSeesNoRoadmapIsEmpty() {
        RoadmapEntity secondary = roadmap(false);
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap, secondary));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(false);
        when(visibility.visibleToGroup(secondary, GROUP_2W1.id())).thenReturn(false);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));

        GroupProgressView view = service.progressOf(cohort, GROUP_2W1.id());

        assertThat(view.totalStudents()).isZero();
        assertThat(view.students()).isEmpty();
        verifyNoInteractions(groupUnits, nodes);
    }

    @Test
    @DisplayName("un roadmap secundario de otra comisión no se cuenta")
    void aSecondaryRoadmapOfAnotherGroupIsNotCounted() {
        RoadmapEntity secondary = roadmap(false);
        CohortGroupContext primaryContext = new CohortGroupContext(List.of(unitOf2w1),
                Map.of(ana, List.of(GROUP_2W1)), Map.of(unitOf2w1.getCourseSectionId(),
                        SectionGroupRestriction.NONE));
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap, secondary));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(true);
        when(visibility.visibleToGroup(secondary, GROUP_2W1.id())).thenReturn(false);
        when(groupUnits.contextOf(RoadmapRef.of(primaryRoadmap))).thenReturn(primaryContext);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1, GROUP_2W2));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        when(nodes.countAvailableBySectionInRoadmaps(List.of(primaryRoadmap.getId())))
                .thenReturn(List.<Object[]>of(new Object[] {unitOf2w1.getId(), 4L}));
        enrolled(ana, 300);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 300, 0, 4));
    }

    @Test
    @DisplayName("un roadmap de ámbito ROADMAP no entra en el avance del curso")
    void aRoadmapScopedToItselfIsExcluded() {
        RoadmapEntity own = roadmap(false);
        own.setProgressScope(ProgressScope.ROADMAP);
        CohortGroupContext primaryContext = new CohortGroupContext(List.of(unitOf2w1),
                Map.of(ana, List.of(GROUP_2W1)), Map.of(unitOf2w1.getCourseSectionId(),
                        SectionGroupRestriction.NONE));
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap, own));
        when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(true);
        when(groupUnits.contextOf(RoadmapRef.of(primaryRoadmap))).thenReturn(primaryContext);
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        when(nodes.countAvailableBySectionInRoadmaps(List.of(primaryRoadmap.getId())))
                .thenReturn(List.<Object[]>of(new Object[] {unitOf2w1.getId(), 4L}));
        enrolled(ana, 300);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);

        assertThat(service.progressOf(cohort, GROUP_2W1.id()).students())
                .containsExactly(new StudentRow(ana, 300, 0, 4));
    }

    /**
     * Cohorte de una sola unidad manual con desafíos superados y contenidos leídos.
     * @param totalNodes nodos disponibles de la unidad
     * @param completedAmount desafíos superados
     * @param readAmount contenidos leídos
     * @return la fila del único alumno de la comisión
     */
    private StudentRow progressOfSingleUnit(long totalNodes, long completedAmount, long readAmount) {
        Section unit = Section.builder().id(UUID.randomUUID()).name("Unidad con contenido").sortOrder(1)
                .nodes(List.of()).build();
        stubPrimaryContext(new CohortGroupContext(List.of(unit),
                Map.of(ana, List.of(GROUP_2W1)), Map.of()), List.<Object[]>of(
                new Object[] {unit.getId(), totalNodes}));
        when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1));
        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        enrolled(ana, 900);
        completed(ana, unit, completedAmount);
        read(ana, unit, readAmount);
        when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);
        return service.progressOf(cohort, GROUP_2W1.id()).students().get(0);
    }

    private RoadmapEntity roadmap(boolean primary) {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", UUID.randomUUID());
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Roadmap " + UUID.randomUUID());
        roadmap.setPrimary(primary);
        return roadmap;
    }

    private static Section unit(String name, int sortOrder) {
        return Section.builder().id(UUID.randomUUID()).name(name).sortOrder(sortOrder)
                .courseSectionId(UUID.randomUUID()).nodes(List.of()).build();
    }

    /**
     * Deja el roadmap principal como único visible para las dos comisiones y
     * su foto de comisiones.
     * @param context foto de comisiones del roadmap
     * @param availableBySection nodos disponibles por unidad
     */
    private void stubPrimaryContext(CohortGroupContext context, List<Object[]> availableBySection) {
        when(roadmaps.findWithGroupsByCourseCohortId(cohort)).thenReturn(List.of(primaryRoadmap));
        lenient().when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W1.id())).thenReturn(true);
        lenient().when(visibility.visibleToGroup(primaryRoadmap, GROUP_2W2.id())).thenReturn(true);
        lenient().when(groupUnits.contextOf(RoadmapRef.of(primaryRoadmap))).thenReturn(context);
        lenient().when(nodes.countAvailableBySectionInRoadmaps(List.of(primaryRoadmap.getId())))
                .thenReturn(availableBySection);
    }

    /** Cohorte con las cuatro unidades y las comisiones indicadas por alumno. */
    private void cohortWith(Map<UUID, List<CourseGroup>> groupsByStudent) {
        Map<UUID, SectionGroupRestriction> restrictions = new HashMap<>();
        restrictions.put(unitOf2w1.getCourseSectionId(),
                new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W1.id())));
        restrictions.put(unitOf2w2.getCourseSectionId(),
                new SectionGroupRestriction(Operator.ANY, List.of(GROUP_2W2.id())));
        restrictions.put(unitOfBoth.getCourseSectionId(),
                new SectionGroupRestriction(Operator.ALL, List.of(GROUP_2W1.id(), GROUP_2W2.id())));
        restrictions.put(commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE);
        stubPrimaryContext(new CohortGroupContext(
                List.of(unitOf2w1, unitOf2w2, unitOfBoth, commonUnit), groupsByStudent, restrictions),
                List.of(new Object[] {unitOf2w1.getId(), 4L}, new Object[] {unitOf2w2.getId(), 3L},
                        new Object[] {unitOfBoth.getId(), 5L}, new Object[] {commonUnit.getId(), 2L}));
        lenient().when(groups.groupsOf(cohort)).thenReturn(List.of(GROUP_2W1, GROUP_2W2));
        lenient().when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(enrollments);
        lenient().when(completedNodes.countCompletedByStudentAndSection(cohort)).thenReturn(completedRows);
        lenient().when(readings.countReadByStudentAndSection(cohort)).thenReturn(readingRows);
    }

    private void enrolled(UUID studentId, long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(cohort);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        enrollments.add(enrollment);
    }

    private void completed(UUID studentId, Section section, long amount) {
        completedRows.add(new Object[] {studentId, section.getId(), amount});
    }

    private void read(UUID studentId, Section section, long amount) {
        readingRows.add(new Object[] {studentId, section.getId(), amount});
    }
}
