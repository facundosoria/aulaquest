package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ChallengeOwnerEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortGroup;
import ar.edu.utn.frc.tup.p4.models.CohortLookup;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CohortRoster;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeOwnerRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 1 de la audiencia de punta a punta sobre H2: el pedido HTTP, la autorizacion, el servicio y las consultas
 * reales. Solo Cursos es de mentira ({@link G02Port}).
 *
 * <p>Cubre los tres endpoints: el profesor escritor edita, el gestor y el administrador solo leen, el alumno
 * consulta su elegibilidad, y una audiencia fuera de la cohorte o de un desafio dado de baja se rechaza.</p>
 */
@SpringBootTest
@Transactional
class ChallengeAudienceIntegrationTest {

    private static final String API = "/api/theoretical-challenge/contents/by-challenge/";
    private static final Instant NOW = Instant.parse("2026-11-13T15:00:00Z");
    private static final UUID CHALLENGE = UUID.fromString("c4a0c0de-0000-4000-8000-000000000001");
    private static final UUID COHORT = UUID.fromString("c4a0c0de-0000-4000-8000-0000000000c0");
    private static final UUID GROUP_A = UUID.fromString("c4a0c0de-0000-4000-8000-00000000000a");
    private static final UUID GROUP_FOREIGN = UUID.fromString("c4a0c0de-0000-4000-8000-00000000000f");
    private static final UUID STUDENT_IN_GROUP = UUID.fromString("c4a0c0de-0000-4000-8000-000000000011");
    private static final UUID STUDENT_LOOSE = UUID.fromString("c4a0c0de-0000-4000-8000-000000000012");
    private static final UUID STUDENT_OUT = UUID.fromString("c4a0c0de-0000-4000-8000-000000000013");
    private static final String TEACHER = "c4a0c0de-0000-4000-8000-000000000021";
    private static final String GESTOR = "c4a0c0de-0000-4000-8000-000000000022";
    private static final String ADMIN = "c4a0c0de-0000-4000-8000-000000000023";
    private static final java.math.BigDecimal POINTS = new java.math.BigDecimal("10.00");

    @Autowired private WebApplicationContext context;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private ChallengeOwnerRepository owners;
    @MockitoBean private G02Port courses;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(courses.lookup(any(), any(), any())).thenReturn(CohortLookup.missing());
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.of(roster()));
        teaches(TEACHER, CohortRole.PROFESSOR, true);
        teaches(GESTOR, CohortRole.GESTOR, true);
        content(COHORT);
    }

    @Test
    @DisplayName("Etapa 1: sin reglas el desafio es para todos y no se le pregunta nada a Cursos")
    void withoutRulesTheChallengeIsForEveryone() throws Exception {
        read(TEACHER, "PROFESSOR")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("ALL"))
                .andExpect(jsonPath("$.groups").isEmpty())
                .andExpect(jsonPath("$.students").isEmpty())
                .andExpect(jsonPath("$.updated_by").doesNotExist());
        verify(courses, never()).rosterOf(any(), any());
    }

    @Test
    @DisplayName("QA H-07: el cuerpo que lee el front lleva los ids de los admitidos, con roster y sin roster")
    void theBodyTheFrontReadsCarriesTheAdmittedIds() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of(STUDENT_LOOSE)).andExpect(status().isOk());

        assertThat(bodyOf(read(TEACHER, "PROFESSOR"))).isEqualTo("""
                {"mode":"RESTRICTED","groups":[{"id":"%s","name":"Grupo A"}],"students":[{"id":"%s"}],"updated_by":"%s","admitted_student_ids":["%s","%s"]}"""
                .formatted(GROUP_A, STUDENT_LOOSE, TEACHER, STUDENT_LOOSE, STUDENT_IN_GROUP));

        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.empty());

        assertThat(bodyOf(read(TEACHER, "PROFESSOR"))).isEqualTo("""
                {"mode":"RESTRICTED","groups":[{"id":"%s","name":null}],"students":[{"id":"%s"}],"updated_by":"%s","admitted_student_ids":["%s"]}"""
                .formatted(GROUP_A, STUDENT_LOOSE, TEACHER, STUDENT_LOOSE));
    }

    /** El cuerpo de la respuesta sin la hora de la ultima edicion, que cambia en cada corrida. */
    private static String bodyOf(final ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString().replaceAll("\"updated_at\":\"[^\"]*\",", "");
    }

    @Test
    @DisplayName("Etapa 1: el profesor restringe a un grupo y a un alumno, y ve los nombres y la auditoria")
    void theTeacherRestrictsToGroupsAndStudents() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of(STUDENT_LOOSE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.groups[0].id").value(GROUP_A.toString()))
                .andExpect(jsonPath("$.groups[0].name").value("Grupo A"))
                .andExpect(jsonPath("$.students[0].id").value(STUDENT_LOOSE.toString()))
                .andExpect(jsonPath("$.updated_by").value(TEACHER))
                .andExpect(jsonPath("$.updated_at").isNotEmpty());

        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.groups[0].name").value("Grupo A"))
                .andExpect(jsonPath("$.admitted_student_ids", containsInAnyOrder(STUDENT_LOOSE.toString(),
                        STUDENT_IN_GROUP.toString())));
    }

    @Test
    @DisplayName("QA H-07: sin reglas no hay lista de admitidos; con grupos y sin roster entran solo los sueltos")
    void admittedStudentsAreNullForEveryoneAndOnlyTheLooseOnesWithoutRoster() throws Exception {
        read(TEACHER, "PROFESSOR").andExpect(jsonPath("$.admitted_student_ids").value(nullValue()));
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of(STUDENT_LOOSE)).andExpect(status().isOk());
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT))).thenReturn(Optional.empty());

        read(TEACHER, "PROFESSOR")
                .andExpect(jsonPath("$.mode").value("RESTRICTED"))
                .andExpect(jsonPath("$.admitted_student_ids", containsInAnyOrder(STUDENT_LOOSE.toString())));
    }

    @Test
    @DisplayName("Etapa 1: un grupo que no es de la cohorte del desafio se rechaza con 422 y su codigo")
    void aGroupOutsideTheCohortIsRejected() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_FOREIGN), List.of())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_GROUP_NOT_IN_COHORT"));
    }

    @Test
    @DisplayName("Etapa 1: un alumno que no esta en el roster de la cohorte se rechaza con 422 y su codigo")
    void aStudentOutsideTheCohortIsRejected() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(), List.of(STUDENT_OUT))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_STUDENT_NOT_IN_COHORT"));
    }

    @Test
    @DisplayName("Etapa 1: dos listas vacias devuelven el desafio a todos")
    void emptyListsReturnTheChallengeToEveryone() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of()).andExpect(status().isOk());

        replace(TEACHER, "PROFESSOR", List.of(), List.of())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("ALL"));
    }

    @Test
    @DisplayName("Etapa 1: gestor y admin no leen ni escriben la audiencia por el permiso legado (403); pendiente de decision")
    void theGestorAndTheAdminAreDeniedUntilTheirPacksGrantRead() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of()).andExpect(status().isOk());

        read(GESTOR, "GESTOR").andExpect(status().isForbidden());
        read(ADMIN, "ADMIN").andExpect(status().isForbidden());
        replace(GESTOR, "GESTOR", List.of(), List.of()).andExpect(status().isForbidden());
        replace(ADMIN, "ADMIN", List.of(), List.of()).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Etapa 1: un desafio dado de baja no se puede editar: 409")
    void aDeactivatedChallengeCannotBeEdited() throws Exception {
        final ChallengeOwnerEntity owner = owners.findById(CHALLENGE).orElseThrow();
        owner.setDeactivatedAt(NOW);

        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of())
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Etapa 1: si Cursos no responde al validar la audiencia, la edicion sale 503 con Retry-After")
    void coursesDownRejectsTheEditWith503() throws Exception {
        when(courses.rosterOf(eq(TestOrganizations.PRIMARY), eq(COHORT)))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("caido")));

        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of())
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
    }

    @Test
    @DisplayName("Etapa 1: un desafio sin curso no se puede restringir (409), pero sí dejar para todos")
    void aChallengeWithoutCohortCannotBeRestricted() throws Exception {
        final ContentEntity content = contents.findFirstByChallengeIdOrderByCreatedAtDesc(CHALLENGE).orElseThrow();
        content.setCourseCohortId(null);

        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_AUDIENCE_NO_COHORT"));
        replace(TEACHER, "PROFESSOR", List.of(), List.of()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Etapa 1: el alumno de la audiencia (suelto o por grupo) puede abrir; el de afuera no, con su motivo")
    void eligibilityFollowsTheRules() throws Exception {
        replace(TEACHER, "PROFESSOR", List.of(GROUP_A), List.of(STUDENT_LOOSE)).andExpect(status().isOk());

        eligibility(STUDENT_IN_GROUP.toString(), "STUDENT")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.reason").value(nullValue()));
        eligibility(STUDENT_LOOSE.toString(), "STUDENT")
                .andExpect(jsonPath("$.eligible").value(true));
        eligibility(STUDENT_OUT.toString(), "STUDENT")
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_IN_AUDIENCE"));
    }

    @Test
    @DisplayName("Etapa 1: sin reglas, cualquier alumno es elegible; y la elegibilidad es solo del alumno")
    void eligibilityIsForEveryoneWithoutRulesAndOnlyForStudents() throws Exception {
        eligibility(STUDENT_OUT.toString(), "STUDENT")
                .andExpect(jsonPath("$.eligible").value(true));
        eligibility(TEACHER, "PROFESSOR").andExpect(status().isForbidden());
    }

    private ResultActions read(final String user, final String role) throws Exception {
        return mvc.perform(as(get(API + CHALLENGE + "/audience"), user, role));
    }

    private ResultActions replace(final String user, final String role, final List<UUID> groups,
                                       final List<UUID> students) throws Exception {
        final Map<String, Object> body = Map.of("groups", groups, "students", students);
        return mvc.perform(as(put(API + CHALLENGE + "/audience"), user, role)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body)));
    }

    private ResultActions eligibility(final String user, final String role) throws Exception {
        return mvc.perform(as(get(API + CHALLENGE + "/eligibility"), user, role));
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request,
                                                    final String user, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, user)
                .header(IdentityHeaders.USER_ROLES, role);
    }

    /**
     * Hace que Cursos reconozca al usuario como miembro de la cohorte. Se stubean las dos consultas: el guard del
     * curso lee la pertenencia con {@code membershipOf} y el resumen con {@code lookup}.
     */
    private void teaches(final String user, final CohortRole role, final boolean canWrite) {
        final UUID id = UUID.fromString(user);
        final CohortMembership membership = new CohortMembership(COHORT, role, true, canWrite);
        when(courses.lookup(TestOrganizations.PRIMARY, COHORT, id)).thenReturn(CohortLookup.member(membership));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, id)).thenReturn(Optional.of(membership));
    }

    private static CohortRoster roster() {
        return new CohortRoster(List.of(new CohortGroup(GROUP_A, "Grupo A")),
                Map.of(STUDENT_IN_GROUP, Set.of(GROUP_A), STUDENT_LOOSE, Set.of()));
    }

    /**
     * El cuestionario del desafio, con su cohorte, y el dueno del desafio (la fila que guarda la baja y la auditoria).
     *
     * @param cohort la cohorte, o null para un desafio sin curso
     */
    private void content(final UUID cohort) {
        owners.save(new ChallengeOwnerEntity(CHALLENGE, TestOrganizations.PRIMARY, TEACHER, NOW));
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, NOW);
        item.addVersion("Explica que es un puerto", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explica\"}", "{}", NOW);
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, NOW);
        content.setChallengeId(CHALLENGE);
        content.setCourseCohortId(cohort);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(POINTS);
        content.addItem(items.saveAndFlush(item).getLatestVersion(), 1, POINTS);
        contents.saveAndFlush(content);
    }
}
