package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.RestrictionsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.models.Section;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU-44 (T-44.1): unidades visibles de un alumno en cada una de sus comisiones.
 * Unitario con Mockito. El escenario base es el criterio de la tarea: una
 * unidad de otra comisión, una de cada comisión del alumno y una sin restricción.
 */
@ExtendWith(MockitoExtension.class)
class GroupUnitsServiceTest {

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private static final CourseGroup GROUP_2W3 = new CourseGroup(UUID.randomUUID(), "2W3");

    /** Roadmaps vigentes. */
    @Mock
    private RoadmapRepository roadmaps;

    /** Comisiones de Courses. */
    @Mock
    private CourseGroupsClient groups;

    /** Restricciones de sección de Courses. */
    @Mock
    private CourseRestrictionsClient restrictions;

    /** Servicio bajo prueba. */
    @InjectMocks
    private GroupUnitsService service;

    private final UUID courseCohortId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final Section unitOf2w1 = unit("Unidad 2W1", 1, UUID.randomUUID());

    private final Section unitOf2w2 = unit("Unidad 2W2", 2, UUID.randomUUID());

    private final Section unitOf2w3 = unit("Unidad 2W3", 3, UUID.randomUUID());

    private final Section commonUnit = unit("Unidad común", 4, UUID.randomUUID());

    private final Section manualUnit = unit("Unidad manual", 5, null);

    private static Section unit(String name, int sortOrder, UUID courseSectionId) {
        return Section.builder().id(UUID.randomUUID()).name(name).sortOrder(sortOrder)
                .courseSectionId(courseSectionId).nodes(List.of()).build();
    }

    private static SectionGroupRestriction onlyFor(CourseGroup... allowed) {
        return new SectionGroupRestriction(Operator.ANY, List.of(allowed).stream().map(CourseGroup::id).toList());
    }

    private void roadmapWith(Section... sections) {
        RoadmapEntity entity = mock(RoadmapEntity.class);
        when(entity.toModel()).thenReturn(Roadmap.builder().id(UUID.randomUUID())
                .courseCohortId(courseCohortId).sections(List.of(sections)).build());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId)).thenReturn(Optional.of(entity));
    }

    private void studentIn(CourseGroup... studentGroups) {
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of(studentId, List.of(studentGroups)));
    }

    /** Restricciones del escenario base: una unidad por comisión y una común sin condiciones. */
    private void baseRestrictions() {
        when(restrictions.restrictionsOf(anyCollection())).thenReturn(Map.of(
                unitOf2w1.getCourseSectionId(), onlyFor(GROUP_2W1),
                unitOf2w2.getCourseSectionId(), onlyFor(GROUP_2W2),
                unitOf2w3.getCourseSectionId(), onlyFor(GROUP_2W3),
                commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE));
    }

    @Test
    @DisplayName("criterio T-44.1: cada comisión del alumno ve su unidad y la común, nunca la de otra comisión")
    void eachGroupSeesItsOwnUnitAndTheUnrestrictedOne() {
        roadmapWith(unitOf2w1, unitOf2w2, unitOf2w3, commonUnit, manualUnit);
        studentIn(GROUP_2W1, GROUP_2W2);
        baseRestrictions();

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups()).extracting(GroupUnits::group).containsExactly(GROUP_2W1, GROUP_2W2);
        assertThat(units.groups().get(0).sectionIds())
                .containsExactly(unitOf2w1.getId(), commonUnit.getId(), manualUnit.getId());
        assertThat(units.groups().get(1).sectionIds())
                .containsExactly(unitOf2w2.getId(), commonUnit.getId(), manualUnit.getId());
        assertThat(units.groups()).allSatisfy(view ->
                assertThat(view.sectionIds()).doesNotContain(unitOf2w3.getId()));
        assertThat(units.sectionIdsWithoutGroupRestriction())
                .containsExactly(commonUnit.getId(), manualUnit.getId());
        assertThat(units.unresolvedSectionIds()).isEmpty();
    }

    @Test
    @DisplayName("solo consulta a Courses las unidades ancladas a una sección")
    void asksCoursesOnlyForLinkedUnits() {
        roadmapWith(unitOf2w1, manualUnit);
        studentIn(GROUP_2W1);
        when(restrictions.restrictionsOf(anyCollection())).thenReturn(Map.of());

        service.unitsOf(courseCohortId, studentId);

        verify(restrictions).restrictionsOf(List.of(unitOf2w1.getCourseSectionId()));
    }

    @Test
    @DisplayName("un alumno sin comisión no tiene vistas, pero se informan las unidades sin restricción")
    void studentWithoutGroupsOnlyHasUnrestrictedUnits() {
        roadmapWith(unitOf2w1, commonUnit);
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of(studentId, List.of()));
        baseRestrictions();

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups()).isEmpty();
        assertThat(units.sectionIdsWithoutGroupRestriction()).containsExactly(commonUnit.getId());
    }

    @Test
    @DisplayName("un alumno que Courses no lista se trata como sin comisión")
    void studentUnknownToCoursesHasNoGroups() {
        roadmapWith(unitOf2w1, commonUnit);
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of());
        baseRestrictions();

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups()).isEmpty();
        assertThat(units.sectionIdsWithoutGroupRestriction()).containsExactly(commonUnit.getId());
    }

    @Test
    @DisplayName("una unidad con sección que Courses no encuentra no se muestra y queda como no resuelta")
    void unitWithSectionMissingInCoursesIsUnresolvedNotPublic() {
        roadmapWith(unitOf2w1, unitOf2w2, commonUnit, manualUnit);
        studentIn(GROUP_2W1);
        when(restrictions.restrictionsOf(anyCollection())).thenReturn(Map.of(
                unitOf2w1.getCourseSectionId(), onlyFor(GROUP_2W1),
                commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE));

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.unresolvedSectionIds()).containsExactly(unitOf2w2.getId());
        assertThat(units.groups().get(0).sectionIds())
                .containsExactly(unitOf2w1.getId(), commonUnit.getId(), manualUnit.getId());
        assertThat(units.sectionIdsWithoutGroupRestriction())
                .containsExactly(commonUnit.getId(), manualUnit.getId());
    }

    @Test
    @DisplayName("una unidad manual es general; no se confunde con una no resuelta")
    void manualUnitIsGeneralNotUnresolved() {
        roadmapWith(manualUnit);
        studentIn(GROUP_2W1);
        when(restrictions.restrictionsOf(anyCollection())).thenReturn(Map.of());

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups().get(0).sectionIds()).containsExactly(manualUnit.getId());
        assertThat(units.sectionIdsWithoutGroupRestriction()).containsExactly(manualUnit.getId());
        assertThat(units.unresolvedSectionIds()).isEmpty();
    }

    @Test
    @DisplayName("una unidad no resuelta tampoco la ve un alumno sin comisión")
    void unresolvedUnitIsHiddenFromAStudentWithoutGroups() {
        roadmapWith(unitOf2w1, commonUnit);
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of());
        when(restrictions.restrictionsOf(anyCollection()))
                .thenReturn(Map.of(commonUnit.getCourseSectionId(), SectionGroupRestriction.NONE));

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups()).isEmpty();
        assertThat(units.sectionIdsWithoutGroupRestriction()).containsExactly(commonUnit.getId());
        assertThat(units.unresolvedSectionIds()).containsExactly(unitOf2w1.getId());
    }

    @Test
    @DisplayName("una unidad oculta, o con un ancestro oculto, no se ofrece a ninguna comisión")
    void hiddenUnitsAndHiddenAncestorsAreExcluded() {
        Section visibleRoot = unit("Visible", 1, null);
        Section hiddenRoot = Section.builder().id(UUID.randomUUID()).name("Oculta").sortOrder(2)
                .visible(false).nodes(List.of()).build();
        Section hiddenParent = Section.builder().id(UUID.randomUUID()).name("Padre oculto").sortOrder(3)
                .visible(false).nodes(List.of()).build();
        Section visibleChild = Section.builder().id(UUID.randomUUID()).name("Zona visible").sortOrder(4)
                .parentSectionId(hiddenParent.getId()).visible(true).nodes(List.of()).build();
        roadmapWith(visibleRoot, hiddenRoot, hiddenParent, visibleChild);
        studentIn(GROUP_2W1);
        when(restrictions.restrictionsOf(anyCollection())).thenReturn(Map.of());

        StudentGroupUnits units = service.unitsOf(courseCohortId, studentId);

        assertThat(units.groups().get(0).sectionIds()).containsExactly(visibleRoot.getId());
        assertThat(units.sectionIdsWithoutGroupRestriction()).containsExactly(visibleRoot.getId());
        assertThat(units.unresolvedSectionIds()).isEmpty();
    }

    @Test
    @DisplayName("una cohorte sin roadmap responde 404")
    void cohortWithoutRoadmapIsNotFound() {
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseCohortId)).thenReturn(Optional.empty());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service.unitsOf(courseCohortId, studentId))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("si Courses no responde las comisiones no se arma una vista parcial")
    void groupsOutageIsPropagated() {
        roadmapWith(unitOf2w1);
        when(groups.groupsByStudent(courseCohortId))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> service.unitsOf(courseCohortId, studentId));
    }

    @Test
    @DisplayName("si Courses no responde las restricciones no se asume 'sin restricción'")
    void restrictionsOutageIsPropagated() {
        roadmapWith(unitOf2w1);
        studentIn(GROUP_2W1);
        when(restrictions.restrictionsOf(anyCollection()))
                .thenThrow(new RestrictionsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> service.unitsOf(courseCohortId, studentId));
    }
}
