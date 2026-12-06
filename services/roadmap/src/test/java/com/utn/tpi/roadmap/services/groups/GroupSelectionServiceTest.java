package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-44 (T-44.2): comisión con la que un alumno ve su recorrido y su avance.
 * Unitario con Mockito sobre la foto real de la cohorte ({@link CohortGroupContext}).
 */
@ExtendWith(MockitoExtension.class)
class GroupSelectionServiceTest {

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private static final CourseGroup GROUP_2W3 = new CourseGroup(UUID.randomUUID(), "2W3");

    /** Matrícula activa con fallback, simulada. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

    /** Unidades visibles por comisión. */
    @Mock
    private GroupUnitsService groupUnits;

    /** Comisiones del curso en Courses, simuladas. */
    @Mock
    private CourseGroupsClient groups;

    private final UUID courseCohortId = UUID.randomUUID();

    /** Roadmap principal que resolvió la ruta por curso (T-17.2). */
    private final RoadmapRef primary = RoadmapRef.primaryOf(courseCohortId, UUID.randomUUID());

    private final UUID studentId = UUID.randomUUID();

    private final Section unitOf2w1 = unit("Unidad 2W1", 1, UUID.randomUUID());

    private final Section unitOf2w2 = unit("Unidad 2W2", 2, UUID.randomUUID());

    private final Section unitOf2w3 = unit("Unidad 2W3", 3, UUID.randomUUID());

    private final Section commonUnit = unit("Unidad común", 4, UUID.randomUUID());

    private final Section unresolvedUnit = unit("Unidad sin resolver", 5, UUID.randomUUID());

    private static Section unit(String name, int sortOrder, UUID courseSectionId) {
        return Section.builder().id(UUID.randomUUID()).name(name).sortOrder(sortOrder)
                .courseSectionId(courseSectionId).nodes(List.of()).build();
    }

    private static SectionGroupRestriction onlyFor(CourseGroup group) {
        return new SectionGroupRestriction(Operator.ANY, List.of(group.id()));
    }

    private GroupSelectionService service() {
        return new GroupSelectionService(enrollmentResolver, groupUnits, groups);
    }

    private void enrolled(boolean active) {
        if (!active) {
            when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                    .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));
            return;
        }
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseCohortId);
        state.setStudentId(studentId);
        state.setActive(true);
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId)).thenReturn(state);
    }

    /** Cohorte con una unidad por comisión, una común y una que Courses no encontró. */
    private void cohortWhereStudentIsIn(CourseGroup... studentGroups) {
        Map<UUID, SectionGroupRestriction> restrictions = new HashMap<>();
        restrictions.put(unitOf2w1.getCourseSectionId(), onlyFor(GROUP_2W1));
        restrictions.put(unitOf2w2.getCourseSectionId(), onlyFor(GROUP_2W2));
        restrictions.put(unitOf2w3.getCourseSectionId(), onlyFor(GROUP_2W3));
        restrictions.put(commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE);
        when(groupUnits.contextOf(primary)).thenReturn(new CohortGroupContext(
                List.of(unitOf2w1, unitOf2w2, unitOf2w3, commonUnit, unresolvedUnit),
                Map.of(studentId, List.of(studentGroups)), restrictions));
    }

    @Test
    @DisplayName("con una sola comisión la elige sola y deja ver su unidad y la común")
    void singleGroupIsSelectedAutomatically() {
        enrolled(true);
        cohortWhereStudentIsIn(GROUP_2W1);

        GroupSelection selection = service().selectionFor(primary, studentId, null).orElseThrow();

        assertThat(selection.availableGroups()).containsExactly(GROUP_2W1);
        assertThat(selection.selectedGroupId()).isEqualTo(GROUP_2W1.id());
        assertThat(selection.visibleSectionIds()).containsExactlyInAnyOrder(unitOf2w1.getId(), commonUnit.getId());
    }

    @Test
    @DisplayName("con varias comisiones y sin elegir responde 400 con las opciones del alumno")
    void severalGroupsRequireASelection() {
        enrolled(true);
        cohortWhereStudentIsIn(GROUP_2W1, GROUP_2W2);

        assertThatExceptionOfType(GroupSelectionRequiredException.class)
                .isThrownBy(() -> service().selectionFor(primary, studentId, null))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getBody().getProperties().get("available_groups")).isEqualTo(List.of(
                            Map.of("id", GROUP_2W1.id(), "name", "2W1"),
                            Map.of("id", GROUP_2W2.id(), "name", "2W2")));
                });
    }

    @Test
    @DisplayName("la comisión elegida define las unidades: las de otra comisión no entran")
    void requestedGroupDefinesTheVisibleUnits() {
        enrolled(true);
        cohortWhereStudentIsIn(GROUP_2W1, GROUP_2W2);

        GroupSelection selection =
                service().selectionFor(primary, studentId, GROUP_2W2.id()).orElseThrow();

        assertThat(selection.availableGroups()).containsExactly(GROUP_2W1, GROUP_2W2);
        assertThat(selection.selectedGroupId()).isEqualTo(GROUP_2W2.id());
        assertThat(selection.visibleSectionIds()).containsExactlyInAnyOrder(unitOf2w2.getId(), commonUnit.getId());
    }

    @Test
    @DisplayName("una comisión ajena, de otra cohorte o inexistente responde el mismo 403")
    void aGroupThatIsNotTheStudentsIsForbidden() {
        enrolled(true);
        cohortWhereStudentIsIn(GROUP_2W1);

        for (UUID notMine : List.of(GROUP_2W3.id(), UUID.randomUUID())) {
            assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> service().selectionFor(primary, studentId, notMine))
                    .satisfies(e -> {
                        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(e.getDetailMessageCode()).isEqualTo("error.group.not-member");
                        assertThat(e.getBody().getProperties()).isNull();
                    });
        }
    }

    @Test
    @DisplayName("un alumno matriculado sin comisión ve solo las unidades generales")
    void enrolledStudentWithoutGroupsSeesTheGeneralUnits() {
        enrolled(true);
        cohortWhereStudentIsIn();

        GroupSelection selection = service().selectionFor(primary, studentId, null).orElseThrow();

        assertThat(selection.availableGroups()).isEmpty();
        assertThat(selection.selectedGroupId()).isNull();
        assertThat(selection.visibleSectionIds()).containsExactly(commonUnit.getId());
    }

    @Test
    @DisplayName("un alumno sin comisión que pide una recibe 403")
    void studentWithoutGroupsCannotRequestOne() {
        enrolled(true);
        cohortWhereStudentIsIn();

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().selectionFor(primary, studentId, GROUP_2W1.id()))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("una unidad no resuelta no entra en ninguna vista")
    void unresolvedUnitIsNeverVisible() {
        enrolled(true);
        cohortWhereStudentIsIn(GROUP_2W1, GROUP_2W2);

        for (CourseGroup group : List.of(GROUP_2W1, GROUP_2W2)) {
            assertThat(service().selectionFor(primary, studentId, group.id()).orElseThrow()
                    .visibleSectionIds()).doesNotContain(unresolvedUnit.getId());
        }
    }

    @Test
    @DisplayName("sin matrícula activa responde 403 antes de resolver comisiones")
    void withoutActiveEnrollmentIsForbiddenBeforeResolvingGroups() {
        when(enrollmentResolver.requireEnrolled(courseCohortId, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseCohortId));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().selectionFor(primary, studentId, null))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.student.not-enrolled");
                });

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().selectionFor(primary, studentId, null))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(groupUnits);
    }

    @Test
    @DisplayName("si Courses no responde se propaga el 503: nunca se asume una vista pública")
    void coursesOutageIsPropagated() {
        enrolled(true);
        when(groupUnits.contextOf(primary))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> service().selectionFor(primary, studentId, null));
    }

    @Test
    @DisplayName("el staff que filtra por comisión ve sus unidades y las generales, ocultas incluidas")
    void staffSeesTheUnitsOfTheGroupItFiltersBy() {
        Section hiddenOf2w1 = Section.builder().id(UUID.randomUUID()).name("Oculta 2W1").sortOrder(6)
                .courseSectionId(UUID.randomUUID()).visible(false).nodes(List.of()).build();
        Map<UUID, SectionGroupRestriction> restrictions = new HashMap<>();
        restrictions.put(unitOf2w1.getCourseSectionId(), onlyFor(GROUP_2W1));
        restrictions.put(unitOf2w2.getCourseSectionId(), onlyFor(GROUP_2W2));
        restrictions.put(commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE);
        restrictions.put(hiddenOf2w1.getCourseSectionId(), onlyFor(GROUP_2W1));
        when(groups.groupsOf(courseCohortId)).thenReturn(List.of(GROUP_2W1, GROUP_2W2));
        when(groupUnits.contextOf(primary)).thenReturn(new CohortGroupContext(
                List.of(unitOf2w1, unitOf2w2, commonUnit, unresolvedUnit, hiddenOf2w1), Map.of(), restrictions));

        assertThat(service().sectionIdsForStaff(primary, GROUP_2W1.id()))
                .containsExactlyInAnyOrder(unitOf2w1.getId(), commonUnit.getId(), hiddenOf2w1.getId());
        verifyNoInteractions(enrollmentResolver);
    }

    @Test
    @DisplayName("el staff que filtra por una comisión que no es del curso recibe 403")
    void staffCannotFilterByAGroupOutsideTheCourse() {
        when(groups.groupsOf(courseCohortId)).thenReturn(List.of(GROUP_2W1));

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().sectionIdsForStaff(primary, GROUP_2W2.id()))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.group.not-member");
                });
        verifyNoInteractions(groupUnits);
    }
}
