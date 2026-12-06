package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;

import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A service reading a cohort always gets the name of its course, even with no session open
 * while the response is written: the messages of other services use that name.
 */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
class CourseCohortNameServicePrincipalTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository baseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    private CourseCohort cohort;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        cohort = cohortRepository.save(new CourseCohort(base, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 12, 1)));
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private MockMvc service(String scopes) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "notifications-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    @Test
    void theCohortsScopeGetsTheCourseName() throws Exception {
        service("MS,course.cohorts.read").perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")));
    }

    @Test
    void theEnrollmentScopeGetsTheCourseName() throws Exception {
        service("MS,course.enrollment.read").perform(get("/api/course/course-cohorts/" + cohort.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_base_name", is("Programacion IV")));
    }
}
