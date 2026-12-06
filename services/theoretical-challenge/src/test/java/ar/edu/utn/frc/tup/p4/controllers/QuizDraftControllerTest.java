package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.QuizDraftService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Borradores del creador de desafios teoricos: el borde HTTP. Solo el profesor (CONTENT_WRITE) entra a los cuatro
 * endpoints, el cuerpo sale en snake_case y el guardado y la lectura responden no-store.
 */
@SpringBootTest
class QuizDraftControllerTest {

    // The gateway sends UUID identities scoped to an organization.
    private static final String TEACHER = "b76ec63a-7200-57be-8d2b-3e8f7943ab96";
    private static final String STUDENT = "8236c937-25c0-5daa-a36a-882e53713fcf";
    private static final UUID COURSE = UUID.fromString("3c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f");
    private static final String BASE = "/api/theoretical-challenge/courses/" + COURSE + "/quiz-draft";
    private static final Instant CREATED = Instant.parse("2026-10-20T12:00:00Z");
    private static final Instant UPDATED = Instant.parse("2026-10-21T12:00:00Z");
    private static final String BODY = "{\"content\":{\"question\":\"Que es un hilo?\"}}";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @MockitoBean
    private QuizDraftService drafts;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String userId,
                                                    final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, userId).header(IdentityHeaders.USER_ROLES, role);
    }

    private static JsonNode question() {
        return JsonNodeFactory.instance.objectNode().put("question", "Que es un hilo?");
    }

    @Test
    @DisplayName("El profesor lee su borrador del curso con 200, curso, fechas en snake_case, contenido y no-store")
    void teacherReadsItsDraftWithNoStore() throws Exception {
        when(drafts.get(TestOrganizations.PRIMARY, TEACHER, COURSE))
                .thenReturn(new QuizDraftResponse(COURSE, CREATED, UPDATED, question()));

        mockMvc.perform(as(get(BASE), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.created_at").value(CREATED.toString()))
                .andExpect(jsonPath("$.updated_at").value(UPDATED.toString()))
                .andExpect(jsonPath("$.content.question").value("Que es un hilo?"))
                .andExpect(jsonPath("$.id").doesNotExist());
    }

    @Test
    @DisplayName("El profesor guarda su borrador con 200, devuelve el resumen y no-store")
    void teacherSavesItsDraftWithNoStore() throws Exception {
        when(drafts.save(TestOrganizations.PRIMARY, TEACHER, COURSE, question()))
                .thenReturn(new QuizDraftSummary(COURSE, CREATED, UPDATED));

        mockMvc.perform(as(put(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY), TEACHER, "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(COURSE.toString()))
                .andExpect(jsonPath("$.created_at").value(CREATED.toString()))
                .andExpect(jsonPath("$.updated_at").value(UPDATED.toString()));
    }

    @Test
    @DisplayName("El profesor borra su borrador con 204 sin cuerpo")
    void teacherDeletesItsDraft() throws Exception {
        mockMvc.perform(as(delete(BASE), TEACHER, "PROFESSOR"))
                .andExpect(status().isNoContent());

        verify(drafts).delete(TestOrganizations.PRIMARY, TEACHER, COURSE);
    }

    @Test
    @DisplayName("Un alumno recibe 403 en los tres endpoints y el servicio no se entera")
    void studentIsForbiddenOnEveryEndpoint() throws Exception {
        mockMvc.perform(as(get(BASE), STUDENT, "STUDENT")).andExpect(status().isForbidden());
        mockMvc.perform(as(put(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY), STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(delete(BASE), STUDENT, "STUDENT")).andExpect(status().isForbidden());

        verifyNoInteractions(drafts);
    }

    @Test
    @DisplayName("Guardar sin content da 400 y el servicio no guarda nada")
    void saveWithoutContentIsBadRequest() throws Exception {
        mockMvc.perform(as(put(BASE).contentType(MediaType.APPLICATION_JSON).content("{}"), TEACHER, "PROFESSOR"))
                .andExpect(status().isBadRequest());

        verify(drafts, never()).save(any(), any(), any(), any());
    }
}
