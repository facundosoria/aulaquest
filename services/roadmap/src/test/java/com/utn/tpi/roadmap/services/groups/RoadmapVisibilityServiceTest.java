package com.utn.tpi.roadmap.services.groups;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-61 (T-61.2): qué roadmaps del curso ve un alumno según sus comisiones y
 * cuándo hace falta preguntarle a Courses.
 */
@ExtendWith(MockitoExtension.class)
class RoadmapVisibilityServiceTest {

    private static final CourseGroup GROUP_2W1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private static final CourseGroup GROUP_2W2 = new CourseGroup(UUID.randomUUID(), "2W2");

    /** Comisiones de Courses. */
    @Mock
    private CourseGroupsClient groups;

    /** Roadmaps vigentes con sus comisiones. */
    @Mock
    private RoadmapRepository roadmaps;

    private final UUID courseCohortId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private RoadmapVisibilityService service() {
        return new RoadmapVisibilityService(groups, roadmaps);
    }

    private RoadmapEntity forEveryone() {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", UUID.randomUUID());
        roadmap.setCourseCohortId(courseCohortId);
        return roadmap;
    }

    private RoadmapEntity forGroups(CourseGroup... allowed) {
        RoadmapEntity roadmap = forEveryone();
        roadmap.setVisibleToAll(false);
        for (CourseGroup group : allowed) {
            roadmap.getGroupIds().add(group.id());
        }
        return roadmap;
    }

    private void studentIn(CourseGroup... studentGroups) {
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of(studentId, List.of(studentGroups)));
    }

    @Test
    @DisplayName("lista el de todos y los de sus comisiones, no los de otra comisión")
    void listsTheRoadmapsForEveryoneAndForTheStudentsGroups() {
        RoadmapEntity everyone = forEveryone();
        RoadmapEntity of2w1 = forGroups(GROUP_2W1);
        RoadmapEntity of2w2 = forGroups(GROUP_2W2);
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId)).thenReturn(List.of(everyone, of2w1, of2w2));
        studentIn(GROUP_2W1);

        assertThat(service().visibleTo(courseCohortId, studentId)).containsExactly(everyone, of2w1);
    }

    @Test
    @DisplayName("un roadmap de varias comisiones lo ve quien está en cualquiera de ellas")
    void aRoadmapForSeveralGroupsIsSeenFromAnyOfThem() {
        RoadmapEntity ofBoth = forGroups(GROUP_2W1, GROUP_2W2);
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId)).thenReturn(List.of(ofBoth));
        studentIn(GROUP_2W2);

        assertThat(service().visibleTo(courseCohortId, studentId)).containsExactly(ofBoth);
    }

    @Test
    @DisplayName("el alumno sin comisión solo ve los roadmaps para todos")
    void aStudentWithoutGroupsSeesOnlyTheRoadmapsForEveryone() {
        RoadmapEntity everyone = forEveryone();
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId))
                .thenReturn(List.of(everyone, forGroups(GROUP_2W1)));
        when(groups.groupsByStudent(courseCohortId)).thenReturn(Map.of());

        assertThat(service().visibleTo(courseCohortId, studentId)).containsExactly(everyone);
    }

    @Test
    @DisplayName("si todos los roadmaps son para todos, no se pregunta a Courses")
    void coursesIsNotAskedWhenEveryRoadmapIsForEveryone() {
        List<RoadmapEntity> all = List.of(forEveryone(), forEveryone());
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId)).thenReturn(all);

        assertThat(service().visibleTo(courseCohortId, studentId)).isEqualTo(all);
        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("las comisiones se leen una sola vez por lista")
    void theGroupsAreReadOncePerList() {
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId))
                .thenReturn(List.of(forGroups(GROUP_2W1), forGroups(GROUP_2W2), forGroups(GROUP_2W1)));
        studentIn(GROUP_2W1);

        assertThat(service().visibleTo(courseCohortId, studentId)).hasSize(2);
        verify(groups, times(1)).groupsByStudent(courseCohortId);
    }

    @Test
    @DisplayName("si Courses no responde, la lista falla en vez de mostrar de más")
    void withCoursesDownTheListFails() {
        when(roadmaps.findWithGroupsByCourseCohortId(courseCohortId)).thenReturn(List.of(forGroups(GROUP_2W1)));
        when(groups.groupsByStudent(courseCohortId))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException()));

        assertThatExceptionOfType(GroupsUnavailableException.class)
                .isThrownBy(() -> service().visibleTo(courseCohortId, studentId));
    }

    @Test
    @DisplayName("entrar a un roadmap de su comisión no falla")
    void enteringARoadmapOfTheStudentsGroupIsAllowed() {
        RoadmapEntity of2w1 = forGroups(GROUP_2W1);
        when(roadmaps.findWithGroupsById(of2w1.getId())).thenReturn(Optional.of(of2w1));
        studentIn(GROUP_2W1);

        assertThatCode(() -> service().requireVisible(of2w1.getId(), studentId)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("entrar a un roadmap de otra comisión es 403 roadmap.not-visible")
    void enteringARoadmapOfAnotherGroupIsForbidden() {
        RoadmapEntity of2w2 = forGroups(GROUP_2W2);
        when(roadmaps.findWithGroupsById(of2w2.getId())).thenReturn(Optional.of(of2w2));
        studentIn(GROUP_2W1);

        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> service().requireVisible(of2w2.getId(), studentId))
                .satisfies(error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(error.getMessageKey()).isEqualTo("roadmap.not-visible");
                });
    }

    @Test
    @DisplayName("entrar a un roadmap para todos no pregunta a Courses")
    void enteringARoadmapForEveryoneDoesNotAskCourses() {
        RoadmapEntity everyone = forEveryone();
        when(roadmaps.findWithGroupsById(everyone.getId())).thenReturn(Optional.of(everyone));

        assertThatCode(() -> service().requireVisible(everyone.getId(), studentId)).doesNotThrowAnyException();
        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("un roadmap que no existe no se decide acá: el 404 lo da la ruta")
    void aMissingRoadmapIsLeftToTheRoute() {
        UUID missing = UUID.randomUUID();
        when(roadmaps.findWithGroupsById(missing)).thenReturn(Optional.empty());

        assertThatCode(() -> service().requireVisible(missing, studentId)).doesNotThrowAnyException();
        verifyNoInteractions(groups);
    }

    @Test
    @DisplayName("la regla: para todos, o al menos una comisión en común")
    void theVisibilityRule() {
        assertThat(RoadmapVisibilityService.isVisible(forEveryone(), Set.of())).isTrue();
        assertThat(RoadmapVisibilityService.isVisible(forGroups(GROUP_2W1), Set.of(GROUP_2W1.id()))).isTrue();
        assertThat(RoadmapVisibilityService.isVisible(forGroups(GROUP_2W1), Set.of(GROUP_2W2.id()))).isFalse();
        assertThat(RoadmapVisibilityService.isVisible(forGroups(GROUP_2W1), Set.of())).isFalse();
    }
}
