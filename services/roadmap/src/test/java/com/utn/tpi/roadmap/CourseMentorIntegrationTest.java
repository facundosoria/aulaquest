package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CourseMentorEntity;
import com.utn.tpi.roadmap.repositories.CourseMentorRepository;
import com.utn.tpi.roadmap.services.CourseMentorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-69.2 (HU-69): personaje guía del curso contra la base real (Flyway V33): el profesor
 * le pone nombre y aspecto, el alumno los lee, y volver a guardar nunca duplica la fila.
 */
@SpringBootTest
class CourseMentorIntegrationTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** Contexto web real. */
    @Autowired
    private WebApplicationContext context;

    /** Personajes persistidos. */
    @Autowired
    private CourseMentorRepository mentors;

    /** Servicio real, para guardar sin pasar por HTTP. */
    @Autowired
    private CourseMentorService service;

    /** Transacciones para la baja lógica directa. */
    @Autowired
    private TransactionTemplate transactions;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** MVC con la cadena de seguridad real. */
    private MockMvc mvc;

    /** Curso de cada test. */
    private final UUID course = UUID.randomUUID();

    /** Profesor dueño. */
    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void professorNamesTheMentorAndTheStudentSeesIt() throws Exception {
        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").isEmpty());

        mvc.perform(put(url()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" Hernán \",\"look\":{\"beardStyle\":\"long\",\"hairColor\":\"#d4d4d8\"}}")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hernán"));

        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hernán"))
                .andExpect(jsonPath("$.data.look.beardStyle").value("long"))
                .andExpect(jsonPath("$.data.look.hairColor").value("#d4d4d8"));
    }

    @Test
    void savingAgainReplacesTheSameRow() {
        service.save(course, "Hernán", null, professor);
        service.save(course, "Marta", null, professor);

        assertEquals(1, mentors.findAll().stream().filter(m -> course.equals(m.getCourseCohortId())).count());
        assertEquals("Marta", service.mentorOf(course).name());
    }

    @Test
    void savingAfterASoftDeleteRestoresTheRow() {
        service.save(course, "Hernán", null, professor);
        UUID firstId = mentors.findByCourseCohortId(course).map(CourseMentorEntity::getId).orElseThrow();
        transactions.executeWithoutResult(status -> mentors.findByCourseCohortId(course)
                .ifPresent(mentor -> {
                    mentor.softDelete();
                    mentors.save(mentor);
                }));
        assertEquals(null, service.mentorOf(course).name());

        service.save(course, "Marta", null, professor);

        assertEquals(firstId, mentors.findByCourseCohortId(course).map(CourseMentorEntity::getId).orElseThrow());
        assertEquals("Marta", service.mentorOf(course).name());
    }

    private String url() {
        return API + "/courses/" + course + "/mentor";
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
