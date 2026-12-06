package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseParameterResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.dto.CourseConfigurationResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Exercises the development Courses contract without platform services. */
class CourseParametersStubControllerTest {

    private final CourseParametersStubController controller = new CourseParametersStubController();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

    @Test
    void servesAllSixGlobalParametersAndCanSimulateIncompleteDefaults() throws Exception {
        assertThat(controller.parameters("OK")).extracting(CourseParameterResponse::key)
                .containsExactly("PAR-01", "PAR-02", "PAR-03", "PAR-04", "PAR-05", "PAR-13");
        assertThat(controller.parameters("partial")).hasSize(5);
        mvc.perform(get("/stubs/course/parameters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));
    }

    @Test
    void effectiveResponseIdentifiesTheRequestedCohortAndUsesSnakeCase() throws Exception {
        UUID cohort = UUID.randomUUID();
        mvc.perform(get("/stubs/course/course-cohorts/{cohort}/configuration", cohort))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_cohort_id").value(cohort.toString()))
                .andExpect(jsonPath("$.parameters.PAR-03.value.mandatory").value(100))
                .andExpect(jsonPath("$.parameters.PAR-03.value.optional").value(50))
                .andExpect(jsonPath("$.parameters.PAR-03.global_version").value(1))
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.courseCohortId").doesNotExist());
    }

    @Test
    void overrideCohortServesACappedRetryCeilingAndRevision() {
        CourseConfigurationResponse overridden = controller.configuration(
                CourseParametersStubController.OVERRIDE_COHORT, "OK");
        CourseConfigurationResponse standard = controller.configuration(UUID.randomUUID(), "OK");

        assertThat(overridden.parameters().get("PAR-13").value()).isEqualTo(1);
        assertThat(overridden.revision()).isEqualTo(1L);
        assertThat(standard.parameters().get("PAR-13").value()).isEqualTo(3);
        assertThat(standard.revision()).isZero();
    }

    @Test
    void servesCohortAiEnabledStateAndCanSimulateDisabledAi() throws Exception {
        UUID cohort = UUID.randomUUID();
        mvc.perform(get("/stubs/course/course-cohorts/{cohort}", cohort))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cohort.toString()))
                .andExpect(jsonPath("$.ai_enabled").value(true));

        mvc.perform(get("/stubs/course/course-cohorts/{cohort}?mode=NO_AI", cohort))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cohort.toString()))
                .andExpect(jsonPath("$.ai_enabled").value(false));

        mvc.perform(get("/stubs/course/course-cohorts/{cohort}", CourseParametersStubController.NO_AI_COHORT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ai_enabled").value(false));
    }

    @Test
    void interruptedDelayPreservesTheInterruptFlag() {
        Thread.currentThread().interrupt();
        try {
            assertThat(controller.parameters("DELAY")).hasSize(6);
            assertThat(Thread.interrupted()).isTrue();
            Thread.currentThread().interrupt();
            assertThat(controller.cohort(UUID.randomUUID(), "DELAY").aiEnabled()).isTrue();
            assertThat(Thread.interrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
