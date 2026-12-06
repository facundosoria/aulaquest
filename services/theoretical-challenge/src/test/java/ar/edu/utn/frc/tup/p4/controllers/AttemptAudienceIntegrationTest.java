package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeAudienceRuleRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 1 de la audiencia en el arranque de un intento: el motor abre el intento por {@code POST /attempts} y la
 * audiencia decide. Sobre H2, con Cursos de mentira ({@link G02Port}).
 *
 * <p>Lo que se prueba: sin reglas no cambia nada, un alumno fuera de la audiencia no abre (403 y sin intento), el
 * grupo y el alumno suelto (y su union) si, y reabrir el mismo intento no se rechaza por audiencia aunque el alumno
 * ya no este en ella.</p>
 */
@SpringBootTest
@Transactional
class AttemptAudienceIntegrationTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");
    private static final UUID COHORT = UUID.fromString("a0d10000-0000-4000-8000-0000000000c0");
    private static final UUID GROUP_A = UUID.fromString("a0d10000-0000-4000-8000-00000000000a");
    private static final UUID IN_GROUP_A = UUID.fromString("a0d10000-0000-4000-8000-000000000011");
    private static final UUID LOOSE = UUID.fromString("a0d10000-0000-4000-8000-000000000012");
    private static final UUID OUTSIDER = UUID.fromString("a0d10000-0000-4000-8000-000000000013");
    private static final String TEACHER = UUID.randomUUID().toString();

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private ChallengeAudienceRuleRepository rules;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private G02Port courses;

    private MockMvc mvc;
    private UUID challengeId;
    private UUID attemptId;

    @BeforeEach
    void aCohortChallengeWithOneQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.lookup(any(), any(), any())).thenReturn(CohortLookup.missing());
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.of(roster()));
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        final ItemEntity saved = items.save(item);
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        final UUID contentId = composer.compose(TestOrganizations.PRIMARY, TEACHER, new ComposeContentRequest(challengeId,
                List.of(new ContentItemRequest(saved.getLatestVersion().getId(), 1, new BigDecimal("100.00"))))).contentId();
        final ContentEntity content = contents.findById(contentId).orElseThrow();
        content.setCourseCohortId(COHORT);
        contents.saveAndFlush(content);
    }

    @Test
    @DisplayName("Etapa 1: sin reglas el intento se abre para cualquier alumno, sin consultar a Cursos")
    void withoutRulesTheAttemptOpens() throws Exception {
        start(attemptId, OUTSIDER.toString()).andExpect(status().isCreated());

        verify(courses, never()).rosterOf(any(), any());
    }

    @Test
    @DisplayName("Etapa 1: un alumno fuera de la audiencia recibe 403 CHALLENGE_NOT_AVAILABLE_FOR_STUDENT y no se crea el intento")
    void anOutsiderIsRejectedAndNoAttemptIsCreated() throws Exception {
        rule(AudienceRuleKind.GROUP, GROUP_A);

        start(attemptId, OUTSIDER.toString())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT"));
        assertThat(draftsOf(attemptId)).isZero();
    }

    @Test
    @DisplayName("Etapa 1: un alumno del grupo de la audiencia abre el intento")
    void aMemberOfTheGroupOpens() throws Exception {
        rule(AudienceRuleKind.GROUP, GROUP_A);

        start(attemptId, IN_GROUP_A.toString()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Etapa 1: un alumno suelto de la audiencia abre el intento, y la union admite a los dos")
    void aLooseStudentAndTheUnionOpen() throws Exception {
        rule(AudienceRuleKind.GROUP, GROUP_A);
        rule(AudienceRuleKind.STUDENT, LOOSE);

        start(attemptId, LOOSE.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), IN_GROUP_A.toString()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Etapa 1: reabrir el mismo intento no se rechaza por audiencia, aunque el alumno ya no este en ella")
    void reopeningTheSameAttemptIsNotRejectedByAudience() throws Exception {
        rule(AudienceRuleKind.GROUP, GROUP_A);
        start(attemptId, IN_GROUP_A.toString()).andExpect(status().isCreated());

        // El profesor cambia la audiencia: ahora solo entra un alumno suelto.
        rules.findByChallengeIdAndDeletedAtIsNull(challengeId).forEach(rule -> rule.markDeleted(NOW));
        rule(AudienceRuleKind.STUDENT, LOOSE);

        start(attemptId, IN_GROUP_A.toString()).andExpect(status().isOk());
        start(UUID.randomUUID(), IN_GROUP_A.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Etapa 1: si Cursos no responde al validar el alumno, el arranque sale 503 con Retry-After")
    void coursesDownRejectsTheStartWith503() throws Exception {
        rule(AudienceRuleKind.GROUP, GROUP_A);
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT)))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("caido")));

        start(attemptId, IN_GROUP_A.toString())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
    }

    private void rule(final AudienceRuleKind kind, final UUID ref) {
        rules.save(new ChallengeAudienceRuleEntity(challengeId, kind, ref, TEACHER, NOW));
    }

    private ResultActions start(final UUID attempt, final String student) throws Exception {
        return mvc.perform(asEngine().contentType(MediaType.APPLICATION_JSON).content("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                """.formatted(attempt, challengeId, student)));
    }

    private int draftsOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Integer.class, attempt);
    }

    private static MockHttpServletRequestBuilder asEngine() {
        return TestOrganizations.withPrimaryScope(TestOrganizations.withCorrectionRequestScope(
                asService(ENGINE, post(BASE + "/attempts"))));
    }

    private static MockHttpServletRequestBuilder asService(final String serviceId,
                                                           final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                .header(IdentityHeaders.SERVICE_ID, serviceId)
                .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST);
    }

    private static CohortRoster roster() {
        return new CohortRoster(List.of(new CohortGroup(GROUP_A, "Grupo A")),
                Map.of(IN_GROUP_A, Set.of(GROUP_A), LOOSE, Set.of()));
    }
}
