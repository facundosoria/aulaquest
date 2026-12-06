package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ContentMarketplace;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * F-02 de punta a punta por HTTP con el {@code CourseBankGuard} real: solo Cursos ({@link G02Port}) se simula.
 * Un docente de otra cohorte recibe 404 al editar, cambiar puntajes o restaurar contenido de cohorte (HU11), y
 * copiar a una cohorte que Cursos no reconoce en la organizacion se rechaza sin dejar nada.
 */
@SpringBootTest
@Transactional
class ContentCohortAccessHttpTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final UUID COHORT = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID OWNER = UUID.fromString("60000000-0000-4000-8000-0000000000a1");
    private static final UUID COLLEAGUE = UUID.fromString("60000000-0000-4000-8000-0000000000a2");
    private static final UUID OUTSIDER = UUID.fromString("60000000-0000-4000-8000-0000000000a3");

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private ContentMarketplace marketplace;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private G02Port courses;

    private MockMvc mvc;
    private UUID challenge;
    private ContentEntity content;
    private Long version;

    @BeforeEach
    void aCohortOwnedContent() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, OWNER.toString(), now);
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        final ItemEntity saved = items.saveAndFlush(item);
        version = saved.getLatestVersion().getId();
        content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), OWNER.toString(), now);
        content.setChallengeId(challenge);
        content.setCourseCohortId(COHORT);
        content.assignOwnership(COHORT, OWNER.toString());
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setGradeScale(10);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(saved.getLatestVersion(), 1, new BigDecimal("100.00"));
        content = contents.saveAndFlush(content);

        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, COLLEAGUE)).thenReturn(Optional.of(
                new CohortMembership(COHORT, CohortRole.PROFESSOR, true, true)));
        when(courses.membershipOf(TestOrganizations.PRIMARY, COHORT, OUTSIDER)).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("F-02: el docente de otra cohorte recibe 404 al editar, cambiar puntajes y restaurar (HU11)")
    void aTeacherOfAnotherCohortGetsNotFound() throws Exception {
        final String itemsJson = "{\"item_version_id\": %d, \"order\": 1, \"points\": 100}".formatted(version);
        final String edit = "{\"content\": {\"challenge_id\": \"%s\", \"items\": [%s]}, \"question_edits\": []}"
                .formatted(challenge, itemsJson);

        mvc.perform(put(PATH + "/" + content.getId()).headers(as(OUTSIDER)).contentType(MediaType.APPLICATION_JSON)
                .content(edit)).andExpect(status().isNotFound());
        mvc.perform(put(PATH + "/" + content.getId() + "/points").headers(as(OUTSIDER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"item_version_id\": %d, \"points\": 100}]}".formatted(version)))
                .andExpect(status().isNotFound());
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(as(OUTSIDER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_id\": \"%s\"}".formatted(content.getId())))
                .andExpect(status().isNotFound());

        // Un colega de la cohorte, en cambio, si escribe: el 404 es por la cohorte y no por la ruta.
        mvc.perform(put(PATH + "/" + content.getId() + "/points").headers(as(COLLEAGUE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\": [{\"item_version_id\": %d, \"points\": 100}]}".formatted(version)))
                .andExpect(status().isOk());
        mvc.perform(put(PATH + "/" + content.getId()).headers(as(COLLEAGUE)).contentType(MediaType.APPLICATION_JSON)
                .content(edit)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("F-01: copiar a una cohorte que Cursos no reconoce en la organizacion se rechaza y no deja nada")
    void aDestinationCohortOfAnotherOrganizationIsRejected() throws Exception {
        final UUID foreignCohort = UUID.randomUUID();
        final UUID destination = UUID.randomUUID();
        final UUID professor = UUID.randomUUID();
        // Cursos responde 404 a una cohorte de otra organizacion: aca eso llega como "sin pertenencia".
        when(courses.membershipOf(TestOrganizations.PRIMARY, foreignCohort, professor)).thenReturn(Optional.empty());
        final String revision = marketplace.describe(challenge).sourceRevision();

        mvc.perform(post(PATH + "/" + challenge + "/copy")
                        .headers(engine()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"source_revision": "%s", "new_challenge_id": "%s", "target_professor_id": "%s",
                                 "destination_course_cohort_id": "%s"}
                                """.formatted(revision, destination, professor, foreignCohort)))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?",
                Integer.class, destination)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ?",
                Integer.class, destination)).isZero();
    }

    private static HttpHeaders as(final UUID teacher) {
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER);
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER);
        headers.add(IdentityHeaders.USER_ID, teacher.toString());
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        return headers;
    }

    private static HttpHeaders engine() {
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE);
        headers.add(IdentityHeaders.SERVICE_ID, "engine-challenge-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, ContentMarketplaceController.COPY_SCOPE);
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER);
        return headers;
    }
}
