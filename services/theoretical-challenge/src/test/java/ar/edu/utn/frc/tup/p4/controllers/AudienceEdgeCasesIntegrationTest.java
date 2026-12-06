package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ChallengeAudienceRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.AudienceMode;
import ar.edu.utn.frc.tup.p4.models.AudienceRuleKind;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.AudienceFixtures.asUser;
import static ar.edu.utn.frc.tup.p4.support.AudienceFixtures.composeInCohort;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Casos borde de la audiencia del desafio (etapa 1), de punta a punta sobre H2: el pedido HTTP de la audiencia, la
 * elegibilidad del alumno y el arranque real del intento ({@code POST /attempts} como motor). Solo Cursos es de
 * mentira ({@link G02Port}).
 *
 * <p>Complementa a {@link ChallengeAudienceIntegrationTest} y a {@link AttemptAudienceIntegrationTest}. El caso "para
 * todos" sin reglas ya lo cubren ellos y no se repite aca.</p>
 */
@SpringBootTest
@Transactional
class AudienceEdgeCasesIntegrationTest {

    private static final String API = "/api/theoretical-challenge/contents/by-challenge/";
    private static final String BASE = "/api/theoretical-challenge";
    private static final String ENGINE = "engine-challenge-service";
    private static final Instant NOW = Instant.parse("2026-11-16T12:00:00Z");
    private static final UUID COHORT = UUID.fromString("e0ce0000-0000-4000-8000-0000000000c0");
    private static final UUID COHORT_OTHER = UUID.fromString("e0ce0000-0000-4000-8000-0000000000c1");
    private static final UUID GROUP_A = UUID.fromString("e0ce0000-0000-4000-8000-00000000000a");
    private static final UUID GROUP_B = UUID.fromString("e0ce0000-0000-4000-8000-00000000000b");
    private static final UUID GROUP_FOREIGN = UUID.fromString("e0ce0000-0000-4000-8000-00000000000f");
    /** Alumno solo del grupo A. */
    private static final UUID STUDENT_A = UUID.fromString("e0ce0000-0000-4000-8000-000000000011");
    /** Alumno solo del grupo B. */
    private static final UUID STUDENT_B = UUID.fromString("e0ce0000-0000-4000-8000-000000000012");
    /** Alumno en los dos grupos. */
    private static final UUID STUDENT_AB = UUID.fromString("e0ce0000-0000-4000-8000-000000000013");
    /** Alumno de la cohorte sin grupo. */
    private static final UUID LOOSE = UUID.fromString("e0ce0000-0000-4000-8000-000000000014");
    /** Alumno que no esta en el roster de la cohorte. */
    private static final UUID NOT_IN_COHORT = UUID.fromString("e0ce0000-0000-4000-8000-000000000099");
    private static final List<UUID> STUDENTS = List.of(STUDENT_A, STUDENT_B, STUDENT_AB, LOOSE, NOT_IN_COHORT);
    private static final String TEACHER = "e0ce0000-0000-4000-8000-000000000021";
    /** Profesor de otro curso: es miembro de COHORT_OTHER, no de COHORT. */
    private static final String TEACHER_OTHER = "e0ce0000-0000-4000-8000-000000000022";
    private static final UUID OUT_OF_ROSTER = UUID.fromString("e0ce0000-0000-4000-8000-000000000098");

    @Autowired private WebApplicationContext context;
    @Autowired private ContentComposer composer;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private ChallengeAudienceRuleRepository rules;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private G02Port courses;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private UUID challengeId;
    private Long bankVersionId;
    private UUID attemptId;

    @BeforeEach
    void aCohortChallengeWithOneQuestion() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.lookup(any(), any(), any())).thenReturn(CohortLookup.missing());
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.of(roster()));
        teaches(TEACHER, COHORT);
        teaches(TEACHER_OTHER, COHORT_OTHER);
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", NOW);
        bankVersionId = items.save(item).getLatestVersion().getId();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        compose();
    }

    @Test
    @DisplayName("Caso 2: con regla de grupo, el alumno del grupo abre y el de otro grupo recibe 403 y NOT_IN_AUDIENCE")
    void aGroupRuleAdmitsOnlyItsMembers() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        eligibility(STUDENT_A.toString(), "STUDENT")
                .andExpect(jsonPath("$.eligible").value(true));
        eligibility(STUDENT_B.toString(), "STUDENT")
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_IN_AUDIENCE"));
        start(attemptId, STUDENT_A.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_B.toString())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT"));
    }

    @Test
    @DisplayName("Caso 3: con regla de alumno suelto, solo ese alumno abre; el resto recibe 403")
    void aStudentRuleAdmitsOnlyThatStudent() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());

        eligibility(LOOSE.toString(), "STUDENT").andExpect(jsonPath("$.eligible").value(true));
        eligibility(STUDENT_A.toString(), "STUDENT").andExpect(jsonPath("$.eligible").value(false));
        start(attemptId, LOOSE.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 4: con grupo y alumno suelto, la union admite a los del grupo y al suelto; el resto no")
    void theGroupAndTheLooseStudentAdmitTheirUnion() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of(LOOSE))
                .andExpect(status().isOk());

        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_AB.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), LOOSE.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 5: alumno en dos grupos entra por el grupo incluido aunque el otro no; y por el otro si ese es el incluido")
    void aStudentInTwoGroupsIsAdmittedByTheOneInTheAudience() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        start(UUID.randomUUID(), STUDENT_AB.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_B), List.of()).andExpect(status().isOk());
        start(UUID.randomUUID(), STUDENT_AB.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 6a: restringido con listas vacias da 422 THEORY_AUDIENCE_EMPTY_RESTRICTION y las reglas previas quedan intactas")
    void aRestrictedAudienceWithoutGroupsOrStudentsIsRejectedAndKeepsTheRules() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_EMPTY_RESTRICTION"));
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, null, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_EMPTY_RESTRICTION"));
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, Arrays.asList((UUID) null), List.of())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_EMPTY_RESTRICTION"));

        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).hasSize(1);
        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.groups[0].id").value(GROUP_A.toString()));
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 6b: mode ALL con listas no vacias da 400 de validacion y no cambia las reglas")
    void modeAllWithListsIsRejectedWith400AndKeepsTheRules() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", AudienceMode.ALL, List.of(GROUP_A), List.of())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).hasSize(1);
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 6c: mode ALL sin listas limpia las reglas y el alumno de afuera vuelve a entrar")
    void modeAllClearsTheRulesAndEveryoneCanOpen() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", AudienceMode.ALL, List.of(), List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("ALL"));

        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).isEmpty();
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Caso 7a: ids duplicados se deduplican y queda una sola regla por grupo y por alumno")
    void duplicatedIdsCollapseIntoOneRule() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A, GROUP_A), List.of(LOOSE, LOOSE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(1))
                .andExpect(jsonPath("$.students.length()").value(1));

        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).hasSize(2);
    }

    @Test
    @DisplayName("Caso 7b: un id inexistente o un profesor como alumno da 422 y no cambia las reglas ni abre a todos")
    void aStudentOutsideTheCohortIsRejectedAndTheRulesStay() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(OUT_OF_ROSTER))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_STUDENT_NOT_IN_COHORT"));
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(UUID.fromString(TEACHER)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_STUDENT_NOT_IN_COHORT"));

        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.groups[0].id").value(GROUP_A.toString()));
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
        start(UUID.randomUUID(), OUT_OF_ROSTER.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 7c: un grupo de otro curso da 422 y no cambia las reglas ni abre a todos")
    void aGroupOfAnotherCourseIsRejectedAndTheRulesStay() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_FOREIGN), List.of())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_GROUP_NOT_IN_COHORT"));

        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).hasSize(1);
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 8: restringido, luego Todos, luego restringido de nuevo: efecto inmediato y las reglas viejas no reaparecen")
    void restrictedThenAllThenRestrictedAgainHasImmediateEffect() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());

        replace(TEACHER, "PROFESSOR", AudienceMode.ALL, List.of(), List.of()).andExpect(status().isOk());
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isCreated());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.groups").isEmpty())
                .andExpect(jsonPath("$.students.length()").value(1))
                .andExpect(jsonPath("$.students[0].id").value(LOOSE.toString()));
        assertThat(rules.findByChallengeIdAndDeletedAtIsNull(challengeId)).hasSize(1);
        eligibility(STUDENT_A.toString(), "STUDENT").andExpect(jsonPath("$.eligible").value(false));
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isForbidden());
        start(UUID.randomUUID(), LOOSE.toString()).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Caso 9: un alumno sacado con el intento abierto reabre (200) y puede ver y entregar (no 403)")
    void aStudentRemovedWhileHisAttemptIsOpenCanReopenAndSubmit() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        start(attemptId, STUDENT_A.toString()).andExpect(status().isCreated());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());

        start(attemptId, STUDENT_A.toString()).andExpect(status().isOk());
        as(get(BASE + "/attempts/" + attemptId + "/student-view"), STUDENT_A.toString(), "STUDENT")
                .andExpect(status().isOk());
        as(post(BASE + "/attempts/" + attemptId + "/submit"), STUDENT_A.toString(), "STUDENT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(true));
    }

    @Test
    @DisplayName("Caso 10: alumno que ya entrego: reabrir ese intento da 409; uno nuevo entra si sigue en la audiencia y 403 si lo sacaron")
    void aStudentWhoAlreadySubmittedGets409OnReopenAndANewAttemptDependsOnTheAudience() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        start(attemptId, STUDENT_A.toString()).andExpect(status().isCreated());
        as(post(BASE + "/attempts/" + attemptId + "/submit"), STUDENT_A.toString(), "STUDENT").andExpect(status().isOk());

        start(attemptId, STUDENT_A.toString()).andExpect(status().isConflict());
        // Intento nuevo: sigue en la audiencia, asi que entra (no hay tope de intentos en esta etapa).
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isCreated());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        start(attemptId, STUDENT_A.toString()).andExpect(status().isConflict());
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 11a: la vista previa del profesor (permiso de escritura del curso) abre fuera de la audiencia y crea el draft")
    void theTeacherPreviewIsExemptFromTheGate() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        start(attemptId, TEACHER).andExpect(status().isCreated());
        assertThat(draftsOf(attemptId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Caso 11b: la exencion es solo del profesor: el alumno fuera de la audiencia sigue con 403")
    void theTeacherPreviewDoesNotOpenTheGateForStudents() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        start(attemptId, TEACHER).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_B.toString())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT"));
    }

    @Test
    @DisplayName("Caso 11c: con Cursos caido, la vista previa no se confirma: 503 con Retry-After y no se crea draft")
    void aRosterDownDoesNotExemptTheTeacherPreview() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(COHORT), eq(UUID.fromString(TEACHER))))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("caido")));

        start(attemptId, TEACHER)
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
        assertThat(draftsOf(attemptId)).isZero();
    }

    @Test
    @DisplayName("Caso 11d: un profesor de otro curso, o con membresia sin permiso de escritura, no tiene exencion: 403")
    void aTeacherWithoutWriteOnTheCohortGetsTheGate() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());

        // Es miembro de COHORT_OTHER, no de COHORT: Cursos no devuelve pertenencia para este curso.
        start(attemptId, TEACHER_OTHER)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CHALLENGE_NOT_AVAILABLE_FOR_STUDENT"));

        final UUID teacherOther = UUID.fromString(TEACHER_OTHER);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, teacherOther))
                .thenReturn(Optional.of(new CohortMembership(COHORT, CohortRole.PROFESSOR, true, false)));
        start(UUID.randomUUID(), TEACHER_OTHER).andExpect(status().isForbidden());
        assertThat(draftsOf(attemptId)).isZero();
    }

    @Test
    @DisplayName("Caso 11e: sin cohorte, la exencion es del autor del cuestionario: el autor abre y otro usuario no")
    void withoutCohortOnlyTheAuthorIsExempt() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        final ContentEntity content = contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId).orElseThrow();
        content.setCourseCohortId(null);
        contents.saveAndFlush(content);

        start(attemptId, TEACHER).andExpect(status().isCreated());
        start(UUID.randomUUID(), TEACHER_OTHER).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Caso 12: alumno da 403; profesor de otro curso da 404 (ownership, no revela el desafio); el profesor del curso si")
    void onlyTheTeacherOfTheCourseReadsAndEditsTheAudience() throws Exception {
        as(get(API + challengeId + "/audience"), STUDENT_A.toString(), "STUDENT").andExpect(status().isForbidden());
        replace(STUDENT_A.toString(), "STUDENT", AudienceMode.ALL, List.of(), List.of())
                .andExpect(status().isForbidden());

        // Profesor de otro curso: el control de propiedad responde 404 (no revela que el desafio existe), no 403.
        read(TEACHER_OTHER, "PROFESSOR").andExpect(status().isNotFound());
        replace(TEACHER_OTHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of())
                .andExpect(status().isNotFound());

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        read(TEACHER, "PROFESSOR").andExpect(status().isOk());
    }

    @Test
    @DisplayName("Caso 13: para cada alumno y cada audiencia, la elegibilidad coincide con el arranque real del intento")
    void eligibilityAgreesWithTheStartForEveryStudentAndRuleSet() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.ALL, List.of(), List.of()).andExpect(status().isOk());
        for (final UUID student : STUDENTS) {
            eligibilityAgreesWithTheStart(student);
        }

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        for (final UUID student : STUDENTS) {
            eligibilityAgreesWithTheStart(student);
        }

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        for (final UUID student : STUDENTS) {
            eligibilityAgreesWithTheStart(student);
        }

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of(LOOSE)).andExpect(status().isOk());
        for (final UUID student : STUDENTS) {
            eligibilityAgreesWithTheStart(student);
        }
    }

    @Test
    @DisplayName("Caso 14a: con Cursos caido, la edicion sale 503 con Retry-After y las reglas quedan intactas")
    void aRosterDownRejectsTheEditAndKeepsTheRules() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        rosterDown();

        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));

        final List<ChallengeAudienceRuleEntity> active = rules.findByChallengeIdAndDeletedAtIsNull(challengeId);
        assertThat(active).hasSize(1);
        assertThat(active.get(0).getRuleKind()).isEqualTo(AudienceRuleKind.STUDENT);
    }

    @Test
    @DisplayName("Caso 14b: con Cursos caido y regla de grupo, el arranque sale 503 y no se crea draft: nadie entra por error")
    void aRosterDownDoesNotOpenTheAttemptWhenTheGateNeedsTheGroups() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        rosterDown();

        start(attemptId, STUDENT_A.toString())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
        start(UUID.randomUUID(), NOT_IN_COHORT.toString()).andExpect(status().isServiceUnavailable());
        assertThat(draftsOf(attemptId)).isZero();
    }

    @Test
    @DisplayName("Caso 14c: con Cursos caido y solo reglas de alumno, el arranque no consulta Cursos: el suelto abre y el resto 403")
    void withOnlyStudentRulesTheStartDoesNotNeedTheRoster() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(), List.of(LOOSE)).andExpect(status().isOk());
        rosterDown();
        clearInvocations(courses);

        start(attemptId, LOOSE.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isForbidden());
        verify(courses, never()).rosterOf(any(), any());
    }

    @Test
    @DisplayName("Caso 15: una version nueva del cuestionario (misma cohorte) conserva las reglas, que van por el desafio")
    void aNewVersionOfTheQuestionnaireKeepsTheRules() throws Exception {
        replace(TEACHER, "PROFESSOR", AudienceMode.RESTRICTED, List.of(GROUP_A), List.of()).andExpect(status().isOk());
        final UUID previous = contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId).orElseThrow().getId();

        compose();

        assertThat(contents.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId).orElseThrow().getId())
                .isNotEqualTo(previous);
        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.groups[0].name").value("Grupo A"));
        start(UUID.randomUUID(), STUDENT_A.toString()).andExpect(status().isCreated());
        start(UUID.randomUUID(), STUDENT_B.toString()).andExpect(status().isForbidden());
    }

    /**
     * Pide la elegibilidad y luego un intento nuevo para el mismo alumno, y exige que digan lo mismo: elegible = 201,
     * fuera = 403.
     *
     * @param student el alumno
     */
    private void eligibilityAgreesWithTheStart(final UUID student) throws Exception {
        final String body = eligibility(student.toString(), "STUDENT").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final boolean eligible = mapper.readTree(body).path("eligible").asBoolean();
        final int opened = start(UUID.randomUUID(), student.toString()).andReturn().getResponse().getStatus();
        assertThat(opened)
                .as("alumno %s con elegible=%s", student, eligible)
                .isEqualTo(eligible ? 201 : 403);
    }

    /** Compone el cuestionario del desafio con la cohorte, como lo deja la carga real. Cada llamada es una version. */
    private void compose() {
        composeInCohort(composer, contents, challengeId, bankVersionId, TEACHER, COHORT);
    }

    private void rosterDown() {
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT)))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("caido")));
    }

    /**
     * Hace que Cursos reconozca al usuario como miembro de la cohorte (el guard lee la pertenencia y el resumen).
     *
     * @param user   el profesor
     * @param cohort la cohorte de la que es miembro
     */
    private void teaches(final String user, final UUID cohort) {
        final UUID id = UUID.fromString(user);
        final CohortMembership membership = new CohortMembership(cohort, CohortRole.PROFESSOR, true, true);
        when(courses.lookup(TestOrganizations.PRIMARY, cohort, id)).thenReturn(CohortLookup.member(membership));
        when(courses.membershipOf(TestOrganizations.PRIMARY, cohort, id)).thenReturn(Optional.of(membership));
    }

    /**
     * Roster con dos grupos. El alumno de los dos grupos (AB) entra por cualquiera de ellos; B solo por el suyo; LOOSE
     * esta en la cohorte sin grupo.
     *
     * @return el roster de la cohorte del desafio
     */
    private static CohortRoster roster() {
        return new CohortRoster(List.of(new CohortGroup(GROUP_A, "Grupo A"), new CohortGroup(GROUP_B, "Grupo B")),
                Map.of(STUDENT_A, Set.of(GROUP_A), STUDENT_B, Set.of(GROUP_B),
                        STUDENT_AB, Set.of(GROUP_A, GROUP_B), LOOSE, Set.of()));
    }

    private ResultActions read(final String user, final String role) throws Exception {
        return as(get(API + challengeId + "/audience"), user, role);
    }

    private ResultActions replace(final String user, final String role, final AudienceMode mode,
                                  final List<UUID> groups, final List<UUID> students) throws Exception {
        final Map<String, Object> body = new LinkedHashMap<>();
        if (mode != null) {
            body.put("mode", mode);
        }
        body.put("groups", groups);
        body.put("students", students);
        return mvc.perform(asUser(put(API + challengeId + "/audience"), user, role)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body)));
    }

    private ResultActions eligibility(final String user, final String role) throws Exception {
        return as(get(API + challengeId + "/eligibility"), user, role);
    }

    private ResultActions start(final UUID attempt, final String student) throws Exception {
        return mvc.perform(asEngine(post(BASE + "/attempts")).contentType(MediaType.APPLICATION_JSON).content("""
                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                """.formatted(attempt, challengeId, student)));
    }

    private int draftsOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.draft_attempt WHERE delivery_id = ?",
                Integer.class, attempt);
    }

    private ResultActions as(final MockHttpServletRequestBuilder request, final String user, final String role)
            throws Exception {
        return mvc.perform(asUser(request, user, role));
    }

    private static MockHttpServletRequestBuilder asEngine(final MockHttpServletRequestBuilder request) {
        return TestOrganizations.withPrimaryScope(TestOrganizations.withCorrectionRequestScope(
                request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST)));
    }
}
