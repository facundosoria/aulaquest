package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.consumers.GlobalConfigurationChangedConsumer;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterValidationResponse;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortParameterOverrideRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.courseParameter.BackofficeParameterCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integration coverage for the effective COURSE-parameter configuration flow. */
@SpringBootTest(properties = "spring.jpa.open-in-view=false")
@Transactional
class CourseParameterConfigurationIntegrationTest {

    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private CourseCohortParameterOverrideRepository overrideRepository;

    @Autowired
    private BackofficeParameterCache cache;

    @Autowired
    private GlobalConfigurationChangedConsumer configurationConsumer;

    @MockitoBean
    private BackofficeParameterClient backofficeClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        overrideRepository.deleteAll();
        professorRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
        cache.invalidateCourseDefaults(TestOrganization.ID);
        when(backofficeClient.fetchCourseDefaults(TestOrganization.ID)).thenReturn(defaults());
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    @Test
    void resolvesDefaultsForAProfessorAndForAService() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort);

        mockMvc.perform(get(configurationPath(cohort.getId()))
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Roles", "PROFESSOR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision", is(0)))
                .andExpect(jsonPath("$.parameters['PAR-12'].mode", is("DEFAULT")))
                .andExpect(jsonPath("$.parameters['PAR-12'].value", is(3)))
                .andExpect(jsonPath("$.parameters['PAR-12'].name", is("Parameter PAR-12")))
                .andExpect(jsonPath("$.parameters['PAR-12'].description", is("Description for PAR-12")))
                .andExpect(jsonPath("$.parameters['PAR-12'].value_type", is("INTEGER")))
                .andExpect(jsonPath("$.parameters['PAR-12'].constraints.min", is(1)))
                .andExpect(jsonPath("$.parameters['t02.quiz.max_attempts'].mode", is("DEFAULT")))
                .andExpect(jsonPath("$.parameters['t02.quiz.max_attempts'].value", is(5)))
                .andExpect(jsonPath("$.parameters['t02.quiz.max_attempts'].name", is("Parameter t02.quiz.max_attempts")))
                .andExpect(jsonPath("$.parameters['t02.quiz.max_attempts'].value_type", is("INTEGER")));

        mockMvc.perform(get(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.key", is("PAR-12")))
                .andExpect(jsonPath("$.value", is(3)))
                .andExpect(jsonPath("$.mode", is("DEFAULT")));

        mockMvc.perform(get("/api/course/course-cohorts/" + cohort.getId() + "/parameters/PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value", is(3)))
                .andExpect(jsonPath("$.mode", is("DEFAULT")))
                .andExpect(jsonPath("$.overridden", is(false)));
    }

    @Test
    void updatesRestoresAndRejectsAStaleOverride() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort);
        BackofficeParameterValidationResponse valid = new BackofficeParameterValidationResponse();
        valid.setValid(true);
        valid.setGlobalVersion(1);
        when(backofficeClient.validate(any(), any(), any())).thenReturn(valid);

        mockMvc.perform(patch(configurationPath(cohort.getId()))
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parameters\":{\"PAR-12\":5}}"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(jsonPath("$.parameters['PAR-12'].mode", is("OVERRIDDEN")))
                .andExpect(jsonPath("$.parameters['PAR-12'].value", is(5)));

        mockMvc.perform(patch(configurationPath(cohort.getId()))
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parameters\":{\"PAR-12\":6}}"))
                .andExpect(status().isConflict());

        mockMvc.perform(delete(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-User-Roles", "PROFESSOR")
                        .header("If-Match", "\"1\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parameters['PAR-12'].mode", is("DEFAULT")))
                .andExpect(jsonPath("$.parameters['PAR-12'].value", is(3)));
    }

    @Test
    void organizationEventUpdatesOnlyTheLoadedOrganizationValue() throws Exception {
        CourseCohort cohort = persistCohort();
        cache.getAll(TestOrganization.ID);
        configurationConsumer.consume("""
                {
                  "event_id":"4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type":"GLOBAL_CONFIGURATION_CHANGED",
                  "event_version":1,
                  "timestamp":"2026-10-16T12:00:00Z",
                  "producer":"tema-12-backoffice-service",
                  "organization_id":"%s",
                  "payload":{"param_key":"PAR-12","parameter_type":"COURSE","value":4,"version":2}
                }
                """.formatted(TestOrganization.ID));

        mockMvc.perform(get(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t08-accounting")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value", is(4)))
                .andExpect(jsonPath("$.global_version", is(2)));
    }

    @Test
    void rejectsAServiceWithoutTheParameterScope() throws Exception {
        CourseCohort cohort = persistCohort();

        mockMvc.perform(get(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS"))
                .andExpect(status().isForbidden());
    }

    @Test
    void exposesOrganizationEffectiveParametersToServicesWithAnOptionalKeyFilter() throws Exception {
        mockMvc.perform(get("/api/course/parameters")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").exists());

        mockMvc.perform(get("/api/course/parameters?key=PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t08-accounting")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key", is("PAR-12")))
                .andExpect(jsonPath("$[1]").doesNotExist());
    }

    @Test
    void serviceParameterEndpointReturnsOnlyTheEffectiveValueForItsOrganization() throws Exception {
        List<BackofficeParameterResponse> organizationBDefaults = defaults();
        organizationBDefaults.getFirst().setValue(9);
        organizationBDefaults.getFirst().setVersion(2);
        when(backofficeClient.fetchCourseDefaults(ORGANIZATION_B)).thenReturn(organizationBDefaults);

        mockMvc.perform(get("/api/course/parameters?key=PAR-12")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value", is(3)));

        mockMvc.perform(get("/api/course/parameters?key=PAR-12")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", ORGANIZATION_B.toString())
                        .param("organization_id", ORGANIZATION_B.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].value", is(9)));
    }

    @Test
    void personQueryCannotSelectAnotherOrganizationsConfiguration() throws Exception {
        CourseCohort cohort = persistCohort();
        assignProfessor(cohort);

        mockMvc.perform(get(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", PROFESSOR_ID)
                        .header("X-User-Roles", "PROFESSOR")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", ORGANIZATION_B.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value", is(3)));
    }

    @Test
    void serviceQueryMismatchIsRejectedEvenWhenTheHeaderIdentifiesOrganizationA() throws Exception {
        CourseCohort cohort = persistCohort();

        mockMvc.perform(get(configurationPath(cohort.getId()) + "/PAR-12")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .param("organization_id", ORGANIZATION_B.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS,course.parameters.read"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/organization-mismatch"));
    }

    @Test
    void rejectsGlobalParameterReadWithoutTheServiceScope() throws Exception {
        mockMvc.perform(get("/api/course/parameters?key=PAR-12")
                        .header("X-Principal-Type", "service")
                        .param("organization_id", TestOrganization.ID.toString())
                        .header("X-Organization-Id", TestOrganization.ID.toString())
                        .header("X-Service-Id", "t03-engine")
                        .header("X-Service-Scopes", "MS"))
                .andExpect(status().isForbidden());
    }

    private CourseCohort persistCohort() {
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase base = courseBaseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        cohort.setStatus(CohortStatus.ACTIVE);
        return cohortRepository.saveAndFlush(cohort);
    }

    private void assignProfessor(CourseCohort cohort) {
        professorRepository.saveAndFlush(CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(PROFESSOR_ID)
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build());
    }

    private List<BackofficeParameterResponse> defaults() {
        return new ArrayList<>(List.of(
                parameter("PAR-12", 3),
                parameter("t02.quiz.max_attempts", 5)));
    }

    private BackofficeParameterResponse parameter(String key, int value) {
        BackofficeParameterResponse response = new BackofficeParameterResponse();
        response.setKey(key);
        response.setName("Parameter " + key);
        response.setDescription("Description for " + key);
        response.setValueType("INTEGER");
        response.setConstraints(java.util.Map.of("min", 1, "max", 100));
        response.setParameterType("COURSE");
        response.setValue(value);
        response.setVersion(1);
        return response;
    }

    private String configurationPath(UUID cohortId) {
        return "/api/course/course-cohorts/" + cohortId + "/configuration";
    }
}
