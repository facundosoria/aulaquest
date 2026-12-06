package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dtos.courses.SubmissionsSummaryResponse.Counts;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.SubmissionsSummaryService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Resumen de entregas en modo {@code on}: lo abre {@code correction.read} y {@code integrity.read} decide si las
 * alertas van con numero o en null, sin dar 403 parcial. El acceso a la cohorte lo prueba el servicio contra Cursos.
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
@Transactional
class SubmissionsSummaryPermissionTest {

    private static final UUID COHORT = UUID.fromString("7f3c1f0e-8a52-4d0b-9a6e-2f1c5b7d9e40");
    private static final String SUMMARY = "/api/theoretical-challenge/courses/" + COHORT + "/submissions-summary";
    private static final UUID CHALLENGE = UUID.fromString("00000000-0000-4000-8000-0000000000c3");

    @Autowired private WebApplicationContext context;
    @Autowired private TestPermissions users;
    @MockitoBean private SubmissionsSummaryService summaries;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    @DisplayName("Resumen de entregas: el docente lee el resumen con alertas y la respuesta no se guarda en cache")
    void theProfessorReadsTheSummaryWithAlerts() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);
        users.allow(professor, Permissions.INTEGRITY_READ);
        when(summaries.summarize(TestOrganizations.PRIMARY, COHORT, professor.toString(), true, 0, 20))
                .thenReturn(response(1L));

        summary(professor, Permissions.PROFESSOR, "").andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.course_cohort_id").value(COHORT.toString()))
                .andExpect(jsonPath("$.totals.open_alerts").value(1))
                .andExpect(jsonPath("$.challenges.content[0].challenge_id").value(CHALLENGE.toString()))
                .andExpect(jsonPath("$.challenges.total_elements").value(1));
    }

    @Test
    @DisplayName("Resumen de entregas: sin integrity.read el resumen responde 200 con las alertas en null")
    void withoutIntegrityTheAlertsAreNull() throws Exception {
        final UUID manager = UUID.randomUUID();
        users.account(manager, TestOrganizations.PRIMARY, "GESTOR");
        users.allow(manager, Permissions.CORRECTION_READ);
        when(summaries.summarize(TestOrganizations.PRIMARY, COHORT, manager.toString(), false, 0, 20))
                .thenReturn(response(null));

        summary(manager, "GESTOR", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.open_alerts").isEmpty())
                .andExpect(jsonPath("$.challenges.content[0].open_alerts").isEmpty());
    }

    @Test
    @DisplayName("Resumen de entregas: sin correction.read da 403 y no llega al servicio")
    void withoutCorrectionReadItIsForbidden() throws Exception {
        final UUID student = UUID.randomUUID();
        users.account(student, TestOrganizations.PRIMARY, "STUDENT");

        summary(student, "STUDENT", "").andExpect(status().isForbidden());
        verify(summaries, never()).summarize(eq(TestOrganizations.PRIMARY), eq(COHORT), anyString(), anyBoolean(),
                anyInt(), anyInt());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"?page=-1", "?size=0", "?size=101"})
    @DisplayName("Resumen de entregas: una paginacion invalida da 400")
    void anInvalidPageIsABadRequest(final String query) throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);

        summary(professor, Permissions.PROFESSOR, query).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Resumen de entregas: una cohorte que no es UUID da 400")
    void aCohortThatIsNotAUuidIsABadRequest() throws Exception {
        final UUID professor = UUID.randomUUID();
        users.account(professor, TestOrganizations.PRIMARY, Permissions.PROFESSOR);

        mvc.perform(get("/api/theoretical-challenge/courses/no-es-uuid/submissions-summary")
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, professor.toString())
                .header(IdentityHeaders.USER_ROLES, Permissions.PROFESSOR))
                .andExpect(status().isBadRequest());
    }

    private static SubmissionsSummaryResponse response(final Long alerts) {
        return new SubmissionsSummaryResponse(COHORT, Instant.parse("2026-11-22T15:00:00Z"), new Counts(1, alerts),
                new PageResponseDto<>(List.of(new ChallengeCounts(CHALLENGE, 1, alerts)), 0, 20, 1, 1));
    }

    private ResultActions summary(final UUID user, final String role, final String query) throws Exception {
        return mvc.perform(get(SUMMARY + query)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user.toString())
                .header(IdentityHeaders.USER_ROLES, role));
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
