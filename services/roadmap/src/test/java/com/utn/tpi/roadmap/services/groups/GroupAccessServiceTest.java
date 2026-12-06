package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.RestrictionsUnavailableException;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-44 (T-44.3): acceso de un alumno a un nodo según todas sus comisiones,
 * evaluando su sección y su actividad, y cuántas consultas a Courses cuesta
 * decidirlo.
 */
@ExtendWith(MockitoExtension.class)
class GroupAccessServiceTest {

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private static final CourseGroup GROUP_2W3 = new CourseGroup(UUID.randomUUID(), "2W3");

    /** Comisiones de Courses. */
    @Mock
    private CourseGroupsClient groups;

    /** Restricciones de sección y de actividad de Courses. */
    @Mock
    private CourseRestrictionsClient restrictions;

    private final UUID courseCohortId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final UUID courseSectionId = UUID.randomUUID();

    private final UUID courseActivityId = UUID.randomUUID();

    private final UUID nodeId = UUID.randomUUID();

    private GroupAccessService service() {
        return new GroupAccessService(groups, restrictions,
                new CourseRestrictionsProperties("http://gateway",
                        "/api/course/course-sections/{courseSectionId}/restrictions",
                        "/api/course/course-activities/{courseActivityId}/restrictions",
                        Duration.ofSeconds(2), null, null, ClientMode.STUB, "America/Argentina/Buenos_Aires"));
    }

    private void sectionRestrictedTo(Operator operator, CourseGroup... allowed) {
        when(restrictions.restrictionsOf(List.of(courseSectionId))).thenReturn(Map.of(courseSectionId,
                new SectionGroupRestriction(operator, ids(allowed))));
    }

    private void activityRestrictedTo(Operator operator, CourseGroup... allowed) {
        when(restrictions.restrictionsOfActivities(List.of(courseActivityId))).thenReturn(Map.of(courseActivityId,
                new SectionGroupRestriction(operator, ids(allowed))));
    }

    private void studentIn(CourseGroup... studentGroups) {
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of(studentId, List.of(studentGroups)));
    }

    private static List<UUID> ids(CourseGroup... courseGroups) {
        return List.of(courseGroups).stream().map(CourseGroup::id).toList();
    }

    @Test
    @DisplayName("criterio T-44.3: alumno de dos comisiones frente a una unidad de una tercera queda restringido")
    void studentOfTwoGroupsIsRestrictedFromAUnitOfAThird() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.RESTRICTED);
    }

    @Test
    @DisplayName("alcanza con pertenecer a una de las comisiones de la unidad, sea cual sea la elegida en el front")
    void anyOfTheStudentsGroupsGrantsAccess() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W2, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);
    }

    @Test
    @DisplayName("con ALL basta con que el alumno esté en una comisión permitida")
    void allOperatorAcceptsAnyRequiredGroup() {
        sectionRestrictedTo(Operator.ALL, GROUP_2W1, GROUP_2W2);
        studentIn(GROUP_2W1);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);
    }

    @Test
    @DisplayName("un alumno sin comisión, o que Courses no lista, queda restringido de una unidad con comisiones")
    void studentWithoutGroupsIsRestricted() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W1);
        studentIn();

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.RESTRICTED);

        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of());

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.RESTRICTED);
    }

    @Test
    @DisplayName("sección general: manda la restricción de la actividad del nodo")
    void generalSectionFallsBackToTheActivityRestriction() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        activityRestrictedTo(Operator.ANY, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, courseActivityId))
                .isEqualTo(UnitGroupAccess.RESTRICTED);
    }

    @Test
    @DisplayName("la sección gana: si deniega no se consulta la actividad")
    void sectionDenialWinsAndSkipsTheActivity() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, courseActivityId))
                .isEqualTo(UnitGroupAccess.RESTRICTED);

        verify(restrictions, times(1)).restrictionsOf(List.of(courseSectionId));
        verify(restrictions, times(0)).restrictionsOfActivities(List.of(courseActivityId));
    }

    @Test
    @DisplayName("con sección y actividad permitidas, el alumno accede")
    void allowedSectionAndAllowedActivityGrantsAccess() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        when(restrictions.restrictionsOfActivities(List.of(courseActivityId)))
                .thenReturn(Map.of(courseActivityId, SectionGroupRestriction.NONE));

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, courseActivityId))
                .isEqualTo(UnitGroupAccess.ALLOWED);
    }

    @Test
    @DisplayName("una actividad que Courses no encuentra es 'sin restricción', nunca deja el nodo sin resolver")
    void activityUnknownToCoursesIsAllowed() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        when(restrictions.restrictionsOfActivities(List.of(courseActivityId))).thenReturn(Map.of());

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, courseActivityId))
                .isEqualTo(UnitGroupAccess.ALLOWED);
    }

    @Test
    @DisplayName("un nodo sin actividad solo evalúa su sección (nunca consulta actividades)")
    void nodeWithoutActivityOnlyEvaluatesTheSection() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("llamadas: sección y actividad limitadas leen las comisiones del alumno una sola vez")
    void sectionAndActivityShareASingleMembershipRead() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W1);
        activityRestrictedTo(Operator.ANY, GROUP_2W2);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, courseActivityId))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        verify(restrictions, times(1)).restrictionsOf(List.of(courseSectionId));
        verify(restrictions, times(1)).restrictionsOfActivities(List.of(courseActivityId));
        verify(groups, times(1)).groupsByStudent(courseCohortId);
    }

    @Test
    @DisplayName("llamadas: una unidad general cuesta una sola consulta y no lee las comisiones del alumno")
    void generalUnitCostsOneCallAndNeverReadsGroups() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        verify(restrictions, times(1)).restrictionsOf(List.of(courseSectionId));
        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("llamadas: una unidad con comisiones cuesta una consulta de restricción y una de membresías")
    void restrictedUnitCostsOneRestrictionCallAndOneMembershipRead() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W1);
        studentIn(GROUP_2W1);

        service().accessOf(courseCohortId, studentId, courseSectionId, null);

        verify(restrictions, times(1)).restrictionsOf(List.of(courseSectionId));
        verify(groups, times(1)).groupsByStudent(courseCohortId);
    }

    @Test
    @DisplayName("llamadas: una unidad manual es general y no consulta a Courses")
    void manualUnitIsAllowedWithoutCalls() {
        assertThat(service().accessOf(courseCohortId, studentId, null, null))
                .isEqualTo(UnitGroupAccess.ALLOWED);

        verifyNoInteractions(restrictions, groups);
    }

    @Test
    @DisplayName("una sección que Courses no encuentra queda sin resolver: nunca se concede acceso")
    void sectionUnknownToCoursesIsUnresolved() {
        when(restrictions.restrictionsOf(List.of(courseSectionId))).thenReturn(Map.of());

        assertThat(service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .isEqualTo(UnitGroupAccess.UNRESOLVED);
        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("si Courses no responde se propaga el 503, sea la restricción o las membresías")
    void coursesOutageIsPropagated() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenThrow(new RestrictionsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> service().accessOf(courseCohortId, studentId, courseSectionId, null))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("si Courses no responde la restricción de la actividad, también se propaga el 503")
    void activityOutageIsPropagated() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        when(restrictions.restrictionsOfActivities(List.of(courseActivityId)))
                .thenThrow(new RestrictionsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(RestrictionsUnavailableException.class)
                .isThrownBy(() -> service().accessOf(courseCohortId, studentId, courseSectionId,
                        courseActivityId))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("si Courses no responde las membresías se propaga el 503")
    void membershipOutageIsPropagated() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W1);
        when(groups.groupsByStudent(courseCohortId))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("caída")));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> service().requireAccess(courseCohortId, studentId, courseSectionId, null,
                        nodeId))
                .satisfies(e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    @DisplayName("requireAccess rechaza con 403 group.restricted la unidad de otra comisión")
    void requireAccessRejectsARestrictedUnit() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().requireAccess(courseCohortId, studentId, courseSectionId, null,
                        nodeId))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.group.restricted");
                });
    }

    @Test
    @DisplayName("requireAccess rechaza con 403 group.restricted la actividad de otra comisión")
    void requireAccessRejectsARestrictedActivity() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        activityRestrictedTo(Operator.ANY, GROUP_2W3);
        studentIn(GROUP_2W1, GROUP_2W2);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().requireAccess(courseCohortId, studentId, courseSectionId,
                        courseActivityId, nodeId))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.group.restricted");
                });
    }

    @Test
    @DisplayName("requireAccess rechaza con 403 node.unit-unresolved la unidad que no se pudo resolver")
    void requireAccessRejectsAnUnresolvedUnit() {
        when(restrictions.restrictionsOf(List.of(courseSectionId))).thenReturn(Map.of());

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().requireAccess(courseCohortId, studentId, courseSectionId, null,
                        nodeId))
                .satisfies(e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getDetailMessageCode()).isEqualTo("error.node.unit-unresolved");
                });
    }

    @Test
    @DisplayName("requireAccess deja pasar una actividad que Courses no encuentra (es 'sin restricción')")
    void requireAccessAllowsAnUnknownActivity() {
        when(restrictions.restrictionsOf(List.of(courseSectionId)))
                .thenReturn(Map.of(courseSectionId, SectionGroupRestriction.NONE));
        when(restrictions.restrictionsOfActivities(List.of(courseActivityId))).thenReturn(Map.of());

        assertThatCode(() -> service().requireAccess(courseCohortId, studentId, courseSectionId,
                courseActivityId, nodeId)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("requireAccess deja pasar al alumno de una de las comisiones de la unidad")
    void requireAccessAllowsAMember() {
        sectionRestrictedTo(Operator.ANY, GROUP_2W1);
        studentIn(GROUP_2W1);

        assertThatCode(() -> service().requireAccess(courseCohortId, studentId, courseSectionId, null,
                nodeId)).doesNotThrowAnyException();
    }
}
