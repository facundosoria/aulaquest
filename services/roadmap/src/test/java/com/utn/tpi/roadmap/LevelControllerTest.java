package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.LevelController;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import com.utn.tpi.roadmap.services.LevelService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.XpScope;
import com.utn.tpi.roadmap.services.XpScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-38 (T-38.2): contrato web del nivel del alumno.
 * El alumno ve solo el suyo ({@code /me}); el profesor, solo en cursos propios.
 */
@WebMvcTest(LevelController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class LevelControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Cálculo de nivel, simulado. */
    @MockitoBean
    private LevelService levelService;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Ruta a roadmap por id, simulada: estas pruebas usan la ruta por curso. */
    @MockitoBean
    private RoadmapResolver roadmapResolver;

    /** Ámbito del XP, simulado: estas pruebas usan la ruta por curso. */
    @MockitoBean
    private XpScopeService xpScopes;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Alumno consultado. */
    private final UUID studentId = UUID.randomUUID();

    /** Profesor del header. */
    private final UUID professorId = UUID.randomUUID();

    /** Roadmap seleccionado para las rutas por curso. */
    private final RoadmapRef visibleRoadmap = RoadmapRef.primaryOf(courseId, UUID.randomUUID());

    /** Ámbito de XP del roadmap seleccionado. */
    private final XpScope visibleScope = new XpScope(courseId, visibleRoadmap.roadmapId());

    /** Las rutas de nivel de alumno resuelven primero el roadmap del curso. */
    @BeforeEach
    void visibleRoadmapForCourse() {
        when(roadmapResolver.ofCourse(courseId)).thenReturn(visibleRoadmap);
        when(xpScopes.scopeOf(visibleRoadmap)).thenReturn(visibleScope);
    }

    /** El alumno ve su nivel y el XP que le falta, tomado del header del Gateway. */
    @Test
    void studentSeesOwnLevel() throws Exception {
        when(levelService.levelIn(visibleScope, studentId))
                .thenReturn(new StudentLevel(1, 450, 0, 500L, 50L, false));

        mvc.perform(get(API + "/courses/" + courseId + "/students/me/level")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value(1))
                .andExpect(jsonPath("$.data.total_xp").value(450))
                .andExpect(jsonPath("$.data.xp_to_next_level").value(50))
                .andExpect(jsonPath("$.data.max_level").value(false));

        verify(roadmapResolver).ofCourse(courseId);
        verify(xpScopes).scopeOf(visibleRoadmap);
        verify(levelService).levelIn(visibleScope, studentId);
    }

    /** En el último nivel no hay siguiente: los campos vienen nulos. */
    @Test
    void studentAtMaxLevel() throws Exception {
        when(levelService.levelIn(visibleScope, studentId))
                .thenReturn(new StudentLevel(10, 13000, 12000, null, null, true));

        mvc.perform(get(API + "/courses/" + courseId + "/students/me/level")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.max_level").value(true))
                .andExpect(jsonPath("$.data.xp_to_next_level").doesNotExist());
    }

    /** Un alumno no inscripto recibe el 403 del servicio. */
    @Test
    void studentNotEnrolledIsForbidden() throws Exception {
        when(levelService.levelIn(visibleScope, studentId))
                .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", courseId));

        mvc.perform(get(API + "/courses/" + courseId + "/students/me/level")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());
    }

    /** Un alumno no puede consultar el nivel de otro por la ruta del profesor. */
    @Test
    void studentCannotSeeOtherStudent() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/students/" + UUID.randomUUID() + "/level")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(levelService);
    }

    /** Sin identidad del Gateway no hay acceso. */
    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get(API + "/courses/" + courseId + "/students/me/level"))
                .andExpect(status().is4xxClientError());

        verifyNoInteractions(levelService);
    }

    /** El profesor dueño ve el nivel de un alumno de su curso. */
    @Test
    void ownerProfessorSeesStudentLevel() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(levelService.levelOf(courseId, studentId))
                .thenReturn(new StudentLevel(2, 500, 500, 1000L, 500L, false));

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/level")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value(2));
    }

    /** Un profesor ajeno al curso recibe 403 y no se calcula nada. */
    @Test
    void foreignProfessorIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/level")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verify(levelService, never()).levelOf(any(), any());
    }

    /** ADMIN ve cualquier alumno sin consultar a Courses. */
    @Test
    void adminSkipsOwnership() throws Exception {
        when(levelService.levelOf(courseId, studentId))
                .thenReturn(new StudentLevel(1, 0, 0, 500L, 500L, false));

        mvc.perform(get(API + "/courses/" + courseId + "/students/" + studentId + "/level")
                        .with(actingAs(Roles.ADMIN, professorId)))
                .andExpect(status().isOk());

        verify(ownership, never()).isOwner(any(), any());
    }

    /**
     * Headers que pondría el Gateway para un usuario.
     * @param role rol del usuario
     * @param userId identificador del usuario
     * @return post-procesador del request
     */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
