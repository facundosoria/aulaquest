package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.StudentAvatarController;
import com.utn.tpi.roadmap.dtos.StudentPetDto;
import com.utn.tpi.roadmap.services.StudentAvatarService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #203: contrato web del avatar 3D del alumno por curso.
 * Solo STUDENT y solo el propio; el alumno sale de {@code X-User-Id}.
 */
@WebMvcTest(StudentAvatarController.class)
@Import(SecurityConfig.class)
@EnableWebSecurity
class StudentAvatarControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica del avatar, simulada. */
    @MockitoBean
    private StudentAvatarService avatarService;

    /** Cohorte de la URL. */
    private final UUID courseId = UUID.randomUUID();

    /** Alumno del header del Gateway. */
    private final UUID studentId = UUID.randomUUID();

    @Test
    void studentReadsOwnAvatar() throws Exception {
        when(avatarService.avatarOf(courseId, studentId)).thenReturn(Optional.of(Map.of("skin", "light")));

        mvc.perform(avatar(courseId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.skin").value("light"));
    }

    @Test
    void studentReadsOwnGlobalAvatar() throws Exception {
        when(avatarService.globalAvatarOf(studentId)).thenReturn(Optional.of(Map.of("skin", "light")));

        mvc.perform(get(API + "/students/me/avatar")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.skin").value("light"));
    }

    @Test
    void studentWithoutGlobalAvatarGetsNull() throws Exception {
        when(avatarService.globalAvatarOf(studentId)).thenReturn(Optional.empty());

        mvc.perform(get(API + "/students/me/avatar")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar").isEmpty());
    }

    @Test
    void studentSavesOwnGlobalAvatar() throws Exception {
        when(avatarService.saveGlobal(studentId, Map.of("skin", "dark")))
                .thenReturn(Map.of("skin", "dark"));

        mvc.perform(put(API + "/students/me/avatar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"avatar\":{\"skin\":\"dark\"}}")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.skin").value("dark"));
    }

    @Test
    void professorIsForbiddenForGlobalAvatar() throws Exception {
        mvc.perform(get(API + "/students/me/avatar")
                        .with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentWithoutAvatarGetsNull() throws Exception {
        when(avatarService.avatarOf(courseId, studentId)).thenReturn(Optional.empty());

        mvc.perform(avatar(courseId).with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar").isEmpty());
    }

    @Test
    void studentSavesOwnAvatar() throws Exception {
        when(avatarService.save(courseId, studentId, Map.of("skin", "dark")))
                .thenReturn(Map.of("skin", "dark"));

        mvc.perform(put(API + "/courses/" + courseId + "/students/me/avatar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"avatar\":{\"skin\":\"dark\"}}")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatar.skin").value("dark"));
    }

    @Test
    void professorIsForbidden() throws Exception {
        mvc.perform(avatar(courseId).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousIsUnauthorized() throws Exception {
        mvc.perform(avatar(courseId)).andExpect(status().isUnauthorized());
    }

    @Test
    void studentReadsPetInCourse() throws Exception {
        when(avatarService.petOf(courseId, studentId))
                .thenReturn(new StudentPetDto("CHICKEN", "A"));

        mvc.perform(get(API + "/courses/" + courseId + "/students/me/pet")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pet").value("CHICKEN"))
                .andExpect(jsonPath("$.data.color").value("A"));
    }

    @Test
    void studentReadsPetGlobal() throws Exception {
        when(avatarService.petOfGlobal(studentId))
                .thenReturn(new StudentPetDto("PENGUIN", null));

        mvc.perform(get(API + "/students/me/pet")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pet").value("PENGUIN"))
                .andExpect(jsonPath("$.data.color").isEmpty());
    }

    @Test
    void studentWithoutPetGetsNull() throws Exception {
        when(avatarService.petOf(courseId, studentId))
                .thenReturn(new StudentPetDto(null, null));

        mvc.perform(get(API + "/courses/" + courseId + "/students/me/pet")
                        .with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pet").isEmpty());
    }

    @Test
    void anonymousIsUnauthorizedForPet() throws Exception {
        mvc.perform(get(API + "/students/me/pet"))
                .andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder avatar(UUID course) {
        return get(API + "/courses/" + course + "/students/me/avatar");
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
