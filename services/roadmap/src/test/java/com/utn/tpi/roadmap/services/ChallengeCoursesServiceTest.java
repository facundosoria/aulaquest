package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.OwnershipUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeCourseDto;
import com.utn.tpi.roadmap.dtos.ChallengeWorldDto;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.security.PlatformAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Cursos y mundo de un desafío: el staff ve todos los cursos, el profesor solo
 * los suyos, y un desafío sin nodo es 404.
 */
@ExtendWith(MockitoExtension.class)
class ChallengeCoursesServiceTest {

    /** Desafío del escenario. */
    private static final UUID CHALLENGE = UUID.randomUUID();

    /** Profesor autenticado. */
    private static final UUID PROFESSOR = UUID.randomUUID();

    /** Curso del profesor. */
    private static final UUID OWN_COURSE = UUID.randomUUID();

    /** Curso de otra persona. */
    private static final UUID OTHER_COURSE = UUID.randomUUID();

    /** Acceso de plataforma, simulado. */
    @Mock
    private PlatformAccess access;

    /** Nodos del roadmap, simulados. */
    @Mock
    private NodeRepository nodes;

    /** Dueño de la cohorte, simulado. */
    @Mock
    private CohortOwnershipClient ownership;

    /** Servicio bajo prueba. */
    @InjectMocks
    private ChallengeCoursesService service;

    private static ChallengeCourseDto pair(UUID courseId) {
        return new ChallengeCourseDto(courseId, UUID.randomUUID());
    }

    @Nested
    @DisplayName("coursesOf")
    class CoursesOf {

        @Test
        @DisplayName("el staff ve todos los cursos sin consultar a Courses")
        void staffSeesEveryCourse() {
            List<ChallengeCourseDto> pairs = List.of(pair(OWN_COURSE), pair(OTHER_COURSE));
            when(nodes.findCoursesByChallengeId(CHALLENGE)).thenReturn(pairs);
            when(access.isPlatformStaff()).thenReturn(true);

            assertThat(service.coursesOf(CHALLENGE, PROFESSOR)).isEqualTo(pairs);

            verifyNoInteractions(ownership);
        }

        @Test
        @DisplayName("el profesor solo ve los cursos de los que es dueño")
        void professorSeesOnlyOwnedCourses() {
            ChallengeCourseDto own = pair(OWN_COURSE);
            when(nodes.findCoursesByChallengeId(CHALLENGE)).thenReturn(List.of(own, pair(OTHER_COURSE)));
            when(ownership.isOwner(PROFESSOR, OWN_COURSE)).thenReturn(true);
            when(ownership.isOwner(PROFESSOR, OTHER_COURSE)).thenReturn(false);

            assertThat(service.coursesOf(CHALLENGE, PROFESSOR)).containsExactly(own);
        }

        @Test
        @DisplayName("un curso repetido en dos nodos se consulta una sola vez")
        void repeatedCourseIsCheckedOnce() {
            when(nodes.findCoursesByChallengeId(CHALLENGE)).thenReturn(List.of(pair(OWN_COURSE), pair(OWN_COURSE)));
            when(ownership.isOwner(PROFESSOR, OWN_COURSE)).thenReturn(true);

            assertThat(service.coursesOf(CHALLENGE, PROFESSOR)).hasSize(2);

            verify(ownership, times(1)).isOwner(PROFESSOR, OWN_COURSE);
        }

        @Test
        @DisplayName("sin nodos devuelve una lista vacía")
        void withoutNodesIsEmpty() {
            when(nodes.findCoursesByChallengeId(CHALLENGE)).thenReturn(List.of());

            assertThat(service.coursesOf(CHALLENGE, PROFESSOR)).isEmpty();
        }

        @Test
        @DisplayName("si Courses no responde falla cerrado")
        void failsClosedWhenCoursesIsDown() {
            when(nodes.findCoursesByChallengeId(CHALLENGE)).thenReturn(List.of(pair(OWN_COURSE)));
            when(ownership.isOwner(any(), any())).thenThrow(new OwnershipUnavailableException(new IllegalStateException()));

            assertThatThrownBy(() -> service.coursesOf(CHALLENGE, PROFESSOR))
                    .isInstanceOf(OwnershipUnavailableException.class);
        }
    }

    @Nested
    @DisplayName("worldOf")
    class WorldOf {

        @Test
        @DisplayName("devuelve la primera asignación")
        void returnsTheFirstAssignment() {
            ChallengeWorldDto first = mock(ChallengeWorldDto.class);
            ChallengeWorldDto second = mock(ChallengeWorldDto.class);
            when(nodes.findWorldsByChallengeId(CHALLENGE, OWN_COURSE)).thenReturn(List.of(first, second));

            assertThat(service.worldOf(CHALLENGE, OWN_COURSE)).isSameAs(first);
        }

        @Test
        @DisplayName("un desafío sin nodo es 404")
        void missingChallengeIsNotFound() {
            when(nodes.findWorldsByChallengeId(CHALLENGE, null)).thenReturn(List.of());

            assertThatThrownBy(() -> service.worldOf(CHALLENGE, null))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getStatusCode().value()).isEqualTo(HttpStatus.NOT_FOUND.value());
                        assertThat(e.getDetailMessageCode()).contains("challenge.not-found-in-roadmap");
                    });
        }
    }
}
