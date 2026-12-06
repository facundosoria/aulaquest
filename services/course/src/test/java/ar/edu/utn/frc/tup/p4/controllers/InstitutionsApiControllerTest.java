package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

@SpringBootTest
@Transactional
class InstitutionsApiControllerTest {

    private static final String USER_ID = "2db91e4f-a408-4b4f-85ec-a68804984cad";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private InstitutionRepository institutionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = buildMockMvcForRole("GESTOR");
    }

    @Test
    void getsAnActiveInstitutionByName() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN Córdoba", true));

        mockMvc.perform(get("/api/course/institution").param("name", "UTN Córdoba"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(institution.getId().toString()))
                .andExpect(jsonPath("$.name").value("UTN Córdoba"));
    }

    @Test
    void ignoresAnInactiveInstitution() throws Exception {
        institutionRepository.save(new Institution("UTN Inactiva", false));

        mockMvc.perform(get("/api/course/institution").param("name", "UTN Inactiva"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void rejectsABlankInstitutionName() throws Exception {
        mockMvc.perform(get("/api/course/institution").param("name", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void allowsAdminRole() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN Córdoba", true));

        buildMockMvcForRole("ADMIN")
                .perform(get("/api/course/institution").param("name", "UTN Córdoba"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(institution.getId().toString()))
                .andExpect(jsonPath("$.name").value("UTN Córdoba"));
    }

    @Test
    void allowsProfessorRole() throws Exception {
        Institution institution = institutionRepository.save(new Institution("UTN Córdoba", true));

        buildMockMvcForRole("PROFESSOR")
                .perform(get("/api/course/institution").param("name", "UTN Córdoba"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(institution.getId().toString()))
                .andExpect(jsonPath("$.name").value("UTN Córdoba"));
    }

    @Test
    void rejectsStudentRole() throws Exception {
        buildMockMvcForRole("STUDENT").perform(get("/api/course/institution").param("name", "UTN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        MockMvc anonymousMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        anonymousMockMvc.perform(get("/api/course/institution").param("name", "UTN"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    private MockMvc buildMockMvcForRole(String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", USER_ID)
                        .header("X-User-Roles", role))
                .build();
    }
}
