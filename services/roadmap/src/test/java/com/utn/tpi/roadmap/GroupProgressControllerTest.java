package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.GroupsUnavailableException;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.GroupProgressController;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupProgressView;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.GroupRef;
import com.utn.tpi.roadmap.dtos.GroupProgressDtos.StudentRow;
import com.utn.tpi.roadmap.services.groups.GroupProgressService;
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

import java.util.List;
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
 * HU-45 (T-45.2): contrato web del avance de una comisión. Solo lo consultan
 * el profesor dueño de la cohorte y ADMIN.
 */
@WebMvcTest(GroupProgressController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GroupProgressControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Armado del avance, simulado. */
    @MockitoBean
    private GroupProgressService groupProgress;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Comisión de la URL. */
    private final UUID groupId = UUID.randomUUID();

    /** Alumno de la comisión. */
    private final UUID studentId = UUID.randomUUID();

    /** Profesor del header. */
    private final UUID professorId = UUID.randomUUID();

    /** Sin size el profesor dueño recibe la primera página por defecto, con los nombres del contrato en snake_case. */
    @Test
    void withoutSizeTheOwnerProfessorGetsTheDefaultPage() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(groupProgress.progressOf(courseId, groupId, 0, GroupProgressService.DEFAULT_PAGE_SIZE))
                .thenReturn(new GroupProgressView(new GroupRef(groupId, "2W1"), 1, 83, 900, 0,
                        List.of(new StudentRow(studentId, 900, 5, 6)), 0, GroupProgressService.DEFAULT_PAGE_SIZE,
                        1, 1));

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.group.id").value(groupId.toString()))
                .andExpect(jsonPath("$.data.group.name").value("2W1"))
                .andExpect(jsonPath("$.data.total_students").value(1))
                .andExpect(jsonPath("$.data.students[0].student_id").value(studentId.toString()))
                .andExpect(jsonPath("$.data.students[0].xp_total").value(900))
                .andExpect(jsonPath("$.data.students[0].completed_nodes").value(5))
                .andExpect(jsonPath("$.data.students[0].total_nodes").value(6))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(GroupProgressService.DEFAULT_PAGE_SIZE))
                .andExpect(jsonPath("$.data.total_elements").value(1))
                .andExpect(jsonPath("$.data.total_pages").value(1));

        verify(groupProgress).progressOf(courseId, groupId, 0, GroupProgressService.DEFAULT_PAGE_SIZE);
        verify(groupProgress, never()).progressOf(courseId, groupId);
    }

    /** El profesor pide una página concreta: el contrato devuelve solo esa página y los totales. */
    @Test
    void ownerProfessorGetsTheRequestedPage() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(groupProgress.progressOf(courseId, groupId, 1, 1)).thenReturn(new GroupProgressView(
                new GroupRef(groupId, "2W1"), 3, 62, 1150, 1,
                List.of(new StudentRow(studentId, 900, 5, 6)), 1, 1, 3, 3));

        mvc.perform(get(url()).param("page", "1").param("size", "1")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(1))
                .andExpect(jsonPath("$.data.total_elements").value(3))
                .andExpect(jsonPath("$.data.total_pages").value(3))
                .andExpect(jsonPath("$.data.total_students").value(3))
                .andExpect(jsonPath("$.data.average_progress").value(62))
                .andExpect(jsonPath("$.data.average_xp").value(1150))
                .andExpect(jsonPath("$.data.students_without_progress").value(1))
                .andExpect(jsonPath("$.data.students.length()").value(1))
                .andExpect(jsonPath("$.data.students[0].student_id").value(studentId.toString()));
    }

    /** Pedir page sin size usa el tamaño por defecto: nadie recibe el roster completo por omisión. */
    @Test
    void pageWithoutSizeUsesTheDefaultSize() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        when(groupProgress.progressOf(courseId, groupId, 3, GroupProgressService.DEFAULT_PAGE_SIZE))
                .thenReturn(new GroupProgressView(new GroupRef(groupId, "2W1"), 70, 62, 1150, 4, List.of(), 3,
                        GroupProgressService.DEFAULT_PAGE_SIZE, 70, 4));

        mvc.perform(get(url()).param("page", "3").with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(3))
                .andExpect(jsonPath("$.data.size").value(GroupProgressService.DEFAULT_PAGE_SIZE));

        verify(groupProgress).progressOf(courseId, groupId, 3, GroupProgressService.DEFAULT_PAGE_SIZE);
    }

    /** Una página negativa se rechaza con 400. */
    @Test
    void negativePageIsRejected() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        mvc.perform(get(url()).param("page", "-1").param("size", "10")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_GROUP_PROGRESS_INVALID"))
                .andExpect(jsonPath("$.params.parameter").value("page"));

        verifyNoInteractions(groupProgress);
    }

    /** size fuera de 1..200 se rechaza con 400, sin caer en el roster completo. */
    @Test
    void sizeOutOfRangeIsRejected() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(true);
        mvc.perform(get(url()).param("size", "0").with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_GROUP_PROGRESS_INVALID"))
                .andExpect(jsonPath("$.params.parameter").value("size"));

        mvc.perform(get(url()).param("size", "201").with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_GROUP_PROGRESS_INVALID"))
                .andExpect(jsonPath("$.params.parameter").value("size"));

        verifyNoInteractions(groupProgress);
    }

    /** ADMIN lo consulta sin ser dueño de la cohorte. */
    @Test
    void adminGetsTheGroupProgressWithoutOwnership() throws Exception {
        when(groupProgress.progressOf(courseId, groupId, 0, GroupProgressService.DEFAULT_PAGE_SIZE)).thenReturn(view());

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total_students").value(1));

        verify(ownership, never()).isOwner(any(), any());
    }

    /** Un profesor ajeno a la cohorte recibe 403 y no se arma nada. */
    @Test
    void foreignProfessorIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(groupProgress);
    }

    /** GESTOR is not ADMIN here: without owning the cohort it gets 403, as on develop. */
    @Test
    void gestorWithoutOwnershipIsForbidden() throws Exception {
        when(ownership.isOwner(professorId, courseId)).thenReturn(false);

        mvc.perform(get(url()).with(actingAs(Roles.GESTOR, professorId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(groupProgress);
    }

    /** El alumno no consulta el avance de sus compañeros, ni siquiera de su comisión. */
    @Test
    void studentIsForbidden() throws Exception {
        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(groupProgress, ownership);
    }

    /** Sin identidad del Gateway no hay respuesta. */
    @Test
    void anonymousIsRejected() throws Exception {
        mvc.perform(get(url())).andExpect(status().isUnauthorized());
    }

    /** Una comisión que no es de la cohorte responde 404. */
    @Test
    void unknownGroupIsNotFound() throws Exception {
        when(groupProgress.progressOf(courseId, groupId, 0, GroupProgressService.DEFAULT_PAGE_SIZE))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "group.not-found", groupId));

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    /** Si Courses no informa las comisiones, responde 503 y no una lista vacía. */
    @Test
    void coursesDownIsServiceUnavailable() throws Exception {
        when(groupProgress.progressOf(courseId, groupId, 0, GroupProgressService.DEFAULT_PAGE_SIZE))
                .thenThrow(new GroupsUnavailableException(new IllegalStateException("Courses caído")));

        mvc.perform(get(url()).with(actingAs(Roles.ADMIN, UUID.randomUUID())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    private String url() {
        return API + "/courses/" + courseId + "/groups/" + groupId + "/progress";
    }

    private GroupProgressView view() {
        return new GroupProgressView(new GroupRef(groupId, "2W1"), 1, 83, 900, 0,
                List.of(new StudentRow(studentId, 900, 5, 6)), null, null, null, null);
    }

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
