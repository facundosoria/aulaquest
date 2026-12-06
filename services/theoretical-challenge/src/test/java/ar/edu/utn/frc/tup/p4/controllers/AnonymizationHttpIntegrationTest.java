package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.services.impl.AnonymizationFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU19 por HTTP, con el servicio, la base y la seguridad reales (H2): la matriz que pide la task de
 * testing (ADMIN 200, cualquier otro rol 403, sin headers 401, intento abierto 409 y re-ejecucion con 0
 * filas), verificando en cada caso lo que quedo guardado y no solo el status.
 */
@SpringBootTest
class AnonymizationHttpIntegrationTest {

    private static final String PATH = "/api/theoretical-challenge/admin/anonymizations";
    private static final String ADMIN = "11a144b7-4088-5369-baec-fbfe563db677";
    private static final String STUDENT = "50102cc8-0ec1-5ab8-b83b-cca040e06bd5";
    private static final String BODY = "{\"student_ids\":[\"" + STUDENT + "\"]}";

    /** Mas que el plazo de retencion por defecto. */
    private static final int EXPIRED_YEARS = 6;

    @Autowired private WebApplicationContext webApplicationContext;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationService evaluations;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private Clock clock;

    private MockMvc mockMvc;
    private AnonymizationFixture fixture;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
        fixture = new AnonymizationFixture(items, contents, drafts, evaluations, jdbc, clock);
        fixture.cleanup();
    }

    @AfterEach
    void tearDown() {
        fixture.cleanup();
    }

    @Test
    @DisplayName("HU19 CA1 - ADMIN: 200 con el resumen, y el alumno ya no aparece en sus intentos")
    void theAdminGets200AndTheStudentIsReplaced() throws Exception {
        final UUID attempt = expiredAttempt();

        mockMvc.perform(asUser(post(PATH), ADMIN, "ADMIN").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executed_by").value(ADMIN))
                .andExpect(jsonPath("$.requested_students").value(1))
                .andExpect(jsonPath("$.anonymized_students").value(1))
                .andExpect(jsonPath("$.anonymized_attempts").value(1))
                .andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain(STUDENT));

        assertThat(fixture.studentOf(attempt)).isNotEqualTo(STUDENT);
    }

    @Test
    @DisplayName("HU19 - un profesor recibe 403 y el alumno sigue igual")
    void aProfessorGets403AndNothingChanges() throws Exception {
        final UUID attempt = expiredAttempt();

        mockMvc.perform(asUser(post(PATH), "prof-1", "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        assertThat(fixture.studentOf(attempt)).isEqualTo(STUDENT);
        assertThat(runCount()).isZero();
    }

    @Test
    @DisplayName("HU19 - el propio alumno recibe 403: no puede anonimizarse a si mismo por este camino")
    void theStudentHimselfGets403() throws Exception {
        final UUID attempt = expiredAttempt();

        mockMvc.perform(asUser(post(PATH), STUDENT, "STUDENT").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());

        assertThat(fixture.studentOf(attempt)).isEqualTo(STUDENT);
    }

    @Test
    @DisplayName("HU19 - sin headers de identidad responde 401 y no cambia nada")
    void withoutHeadersGets401() throws Exception {
        final UUID attempt = expiredAttempt();

        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());

        assertThat(fixture.studentOf(attempt)).isEqualTo(STUDENT);
        assertThat(runCount()).isZero();
    }

    @Test
    @DisplayName("HU19 / D13 - un intento abierto da 409 con ErrorApi, solo conteos, y no cambia nada")
    void anOpenAttemptGets409() throws Exception {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.openAttempt(quiz, STUDENT, clock.instant(), null);

        mockMvc.perform(asUser(post(PATH), ADMIN, "ADMIN").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(containsString("anonymization.retention_not_met")))
                .andExpect(jsonPath("$.message").value(containsString("open_attempts: 1")))
                .andExpect(jsonPath("$.message").value(not(containsString(STUDENT))));

        assertThat(fixture.studentOf(attempt)).isEqualTo(STUDENT);
        assertThat(runCount()).isZero();
    }

    @Test
    @DisplayName("HU19 - re-ejecutar el mismo lote da 200 con 0 alumnos y 0 intentos, y queda registrado igual")
    void rerunningGets200WithZeroRows() throws Exception {
        expiredAttempt();
        mockMvc.perform(asUser(post(PATH), ADMIN, "ADMIN").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        mockMvc.perform(asUser(post(PATH), ADMIN, "ADMIN").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requested_students").value(1))
                .andExpect(jsonPath("$.anonymized_students").value(0))
                .andExpect(jsonPath("$.anonymized_attempts").value(0));

        assertThat(runCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("HU19 (extra) - el ADMIN lee el historial real, sin identificadores de alumnos")
    void theAdminReadsTheRealHistory() throws Exception {
        expiredAttempt();
        mockMvc.perform(asUser(post(PATH), ADMIN, "ADMIN").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        mockMvc.perform(asUser(get(PATH), ADMIN, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].executed_by").value(ADMIN))
                .andExpect(jsonPath("$.items[0].anonymized_students").value(1))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain(STUDENT));
    }

    @Test
    @DisplayName("HU19 (extra) - una pagina invalida del historial da 400")
    void anInvalidHistoryPageGets400() throws Exception {
        mockMvc.perform(asUser(get(PATH), ADMIN, "ADMIN").param("size", "0"))
                .andExpect(status().isBadRequest());
    }

    private UUID expiredAttempt() {
        final AnonymizationFixture.Quiz quiz = fixture.quiz();
        final UUID attempt = fixture.submitted(quiz, STUDENT, true, true);
        fixture.backdate(attempt, fixture.yearsAgo(EXPIRED_YEARS));
        return attempt;
    }

    private int runCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.anonymization_run", Integer.class);
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder builder,
                                                        final String userId, final String roles) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, roles);
    }
}

