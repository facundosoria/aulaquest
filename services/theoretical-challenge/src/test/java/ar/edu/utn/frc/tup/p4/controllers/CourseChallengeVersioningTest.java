package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.events.ChallengeArchivedHandler;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G01Port;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Parte A: permisos por curso, versiones historicas, restauracion y baja definitiva. */
@SpringBootTest
@Transactional
class CourseChallengeVersioningTest {
    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String SETTLED_VERSIONS = "/api/theoretical-challenge/corrections/settled/versions";
    private static final UUID COURSE = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000099");
    private static final UUID AUTHOR = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String COPY_EDIT = "{\"statement\":\"Pregunta corregida\",\"type\":\"MULTIPLE_CHOICE\","
            + "\"payload\":{\"options\":[\"a\",\"b\"]},\"criterion\":{\"correct_index\":0}}";

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private ChallengeHistoryRepository history;
    @Autowired private ChallengeArchivedHandler archived;
    @Autowired private EntityManager entityManager;
    @Autowired private JsonMapper mapper;
    @MockitoBean private G02Port courses;
    @MockitoBean private G01Port users;
    private MockMvc mvc;
    private UUID challenge;
    private UUID original;

    @BeforeEach
    void composeInCourse() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        membership(AUTHOR, CohortRole.PROFESSOR, true);
        membership(OTHER, CohortRole.PROFESSOR, true);
        final ItemEntity question = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR.toString(), Instant.now());
        question.addVersion("Pregunta del curso", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());
        final long version = items.saveAndFlush(question).getLatestVersion().getId();
        final String response = mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(composition(version)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        original = UUID.fromString(mapper.readTree(response).path("content_id").asText());
    }

    @Test
    @DisplayName("A1-A4 / CI-72: otro profesor edita copias del curso y restaura una version dada de baja")
    void anotherTeacherEditsAndRestoresHistoricalVersion() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        final String edited = mvc.perform(put(PATH + "/" + original).headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":" + composition(copy) + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final UUID editedId = UUID.fromString(mapper.readTree(edited).path("content_id").asText());
        assertThat(contents.findById(editedId).orElseThrow().getAuthorId()).isEqualTo(OTHER.toString());
        assertThat(contents.findById(original).orElseThrow().isDeleted()).isTrue();
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk());
        final String restored = mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore")
                .headers(headers(OTHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(mapper.readTree(restored).path("content_id").asText()).isNotEqualTo(original.toString());
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/history").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].operation").value("CREATE"))
                .andExpect(jsonPath("$[2].operation").value("RESTORE"))
                .andExpect(jsonPath("$[2].version_number").value(3))
                .andExpect(jsonPath("$[2].restored_from_content_id").value(original.toString()));
    }

    @Test
    @DisplayName("Front #1840: la edicion informa el curso y el historial nombra a sus autores en un pedido")
    void editViewCarriesCourseAndHistoryCarriesActorNames() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        mvc.perform(put(PATH + "/" + original).headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":" + composition(copy) + "}"))
                .andExpect(status().isOk());
        when(users.displayNamesOf(eq(TestOrganizations.PRIMARY), anyCollection()))
                .thenReturn(Map.of(AUTHOR.toString(), "Ana Autora"));
        mvc.perform(get(PATH + "/by-challenge/" + challenge).headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.course_cohort_id").value(COURSE.toString()));
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/history").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].actor_id").value(AUTHOR.toString()))
                .andExpect(jsonPath("$[0].actor_name").value("Ana Autora"))
                .andExpect(jsonPath("$[0].actor_role").value("PROFESSOR"))
                .andExpect(jsonPath("$[1].actor_id").value(OTHER.toString()))
                .andExpect(jsonPath("$[1].actor_name").doesNotExist());
        verify(users, times(1)).displayNamesOf(TestOrganizations.PRIMARY,
                List.of(AUTHOR.toString(), OTHER.toString()));
        verify(users, never()).displayNameOf(any(UUID.class), anyString());
    }

    @Test
    @DisplayName("A1: gestor escribe; solo lectura y administrador leen pero no escriben")
    void permissionMatrix() throws Exception {
        membership(OTHER, CohortRole.PROFESSOR_READ_ONLY, true);
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk());
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(headers(OTHER, "ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(headers(OTHER, "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isForbidden());
        membership(OTHER, CohortRole.GESTOR, true);
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(headers(OTHER, "GESTOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A1-A7: un ajeno no lee claves, historial ni colas del curso")
    void outsiderCannotReadCourseData() throws Exception {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, OTHER)).thenReturn(Optional.empty());
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/history").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/theoretical-challenge/corrections/pending").param("cohortId", COURSE.toString())
                .headers(headers(OTHER, "PROFESSOR"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU112: otra organizacion no ve el cuestionario ni su historial: 404, nunca 403")
    void anotherOrganizationGetsNotFound() throws Exception {
        final HttpHeaders foreign = headers(AUTHOR, "PROFESSOR");
        foreign.set(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.OTHER_HEADER);
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(foreign)).andExpect(status().isNotFound());
        mvc.perform(get(PATH + "/by-challenge/" + challenge).headers(foreign)).andExpect(status().isNotFound());
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/history").headers(foreign))
                .andExpect(status().isNotFound());
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/deactivation-check").headers(foreign))
                .andExpect(status().isNotFound());
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(foreign)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A5: impacto sin cambios no escribe historial ni modifica puntajes")
    void pointsImpactDoesNotWrite() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        mvc.perform(post(PATH + "/" + original + "/points/impact").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"item_version_id\":" + copy + ",\"points\":100}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affected_count").value(0));
        assertThat(history.findByOrganizationIdAndChallengeIdOrderByIdAsc(TestOrganizations.PRIMARY, challenge)).hasSize(1);
    }

    @Test
    @DisplayName("A3: cambiar solo configuracion crea una version con un unico EDIT_CONFIG")
    void configurationChangeRecordsOneEvent() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        final String request = composition(copy).replace("\"items\":", "\"shuffle_questions\":true,\"items\":");
        mvc.perform(put(PATH + "/" + original).headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":" + request + "}"))
                .andExpect(status().isOk());
        assertThat(history.findByOrganizationIdAndChallengeIdOrderByIdAsc(TestOrganizations.PRIMARY, challenge)).extracting(entry -> entry.getOperation().name())
                .containsExactly("CREATE", "EDIT_CONFIG");
    }

    @Test
    @DisplayName("A6: check bloquea intentos abiertos y archivado es idempotente, conserva lecturas")
    void archiveIsTerminalAndIdempotent() throws Exception {
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(UUID.randomUUID()).contentId(original)
                .studentId("student").createdAt(Instant.now()).updatedAt(Instant.now()).build());
        mvc.perform(get(PATH + "/by-challenge/" + challenge + "/deactivation-check")
                .headers(headers(OTHER, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(false)).andExpect(jsonPath("$.open_attempts").value(1));
        final String event = mapper.writeValueAsString(java.util.Map.of("event_id", UUID.randomUUID(),
                "event_type", "CHALLENGE_ARCHIVED", "event_version", 1, "organization_id", TestOrganizations.PRIMARY,
                "timestamp", Instant.now(),
                "producer", "tema-03-challenges-service", "payload", java.util.Map.of("challenge_id", challenge,
                        "archived_at", Instant.now(), "performed_by_user_id", AUTHOR)));
        archived.handle(event, null);
        archived.handle(event, null);
        entityManager.flush();
        assertThat(history.findByOrganizationIdAndChallengeIdOrderByIdAsc(TestOrganizations.PRIMARY, challenge)).hasSize(2);
        mvc.perform(post(PATH + "/by-challenge/" + challenge + "/restore").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content_id\":\"" + original + "\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get(PATH + "/" + original + "/teacher-view").headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("A2 / I1: la copia del cuestionario por /items pide escribir en el curso y un desafio activo")
    void copyEditThroughBankFollowsTheCourse() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion()
                .getItem().getId();
        membership(AUTHOR, CohortRole.PROFESSOR_READ_ONLY, true);
        mvc.perform(put("/api/theoretical-challenge/items/" + copy).headers(headers(AUTHOR, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isForbidden());
        membership(AUTHOR, CohortRole.PROFESSOR, true);
        archived.handle(archivedEvent(challenge), null);
        entityManager.flush();
        mvc.perform(put("/api/theoretical-challenge/items/" + copy).headers(headers(AUTHOR, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isConflict());
        final long version = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        mvc.perform(put(PATH + "/" + original + "/points").headers(headers(AUTHOR, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"item_version_id\":" + version + ",\"points\":100}]}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Reglas por curso: otro docente con escritura edita y simula la copia ajena; un no miembro recibe 404")
    void anotherCourseWriterEditsACopyHeDidNotMake() throws Exception {
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion()
                .getItem().getId();
        final UUID outsider = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, outsider)).thenReturn(Optional.empty());
        mvc.perform(put("/api/theoretical-challenge/items/" + copy).headers(headers(outsider, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isNotFound());
        mvc.perform(post("/api/theoretical-challenge/items/" + copy + "/impact").headers(headers(outsider, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isNotFound());

        membership(OTHER, CohortRole.PROFESSOR_READ_ONLY, false);
        mvc.perform(post("/api/theoretical-challenge/items/" + copy + "/impact").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isForbidden());

        membership(OTHER, CohortRole.PROFESSOR, true);
        mvc.perform(post("/api/theoretical-challenge/items/" + copy + "/impact").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(COPY_EDIT)).andExpect(status().isOk());
        mvc.perform(post("/api/theoretical-challenge/items/impact-preview").headers(headers(OTHER, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(previewOf(copy))).andExpect(status().isOk());
        mvc.perform(post("/api/theoretical-challenge/items/impact-preview").headers(headers(outsider, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(previewOf(copy))).andExpect(status().isNotFound());
    }

    /** La vista previa conjunta de una edicion de la copia: el mismo cuerpo que el guardado del cuestionario. */
    private static String previewOf(final long copy) {
        return "{\"question_edits\":[{\"item_id\":" + copy + ",\"question\":" + COPY_EDIT + "}]}";
    }

    @Test
    @DisplayName("Reglas por curso: el curso de un desafio no se asigna despues a uno compuesto sin curso (409)")
    void aChallengeWithoutCourseCannotJoinOneLater() throws Exception {
        final UUID free = UUID.randomUUID();
        final long version = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(withoutCourse(free, version))).andExpect(status().isCreated());
        mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(withCourse(free, version))).andExpect(status().isConflict());
        mvc.perform(get(PATH + "/by-challenge/" + free).headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A7 / B1: sin cohortId solo aparece lo propio sin curso; el curso se lista con su cohortId")
    void withoutCohortIdTheAuthorNoLongerSeesCourseContent() throws Exception {
        mvc.perform(get(PATH).headers(headers(AUTHOR, "PROFESSOR"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].content_id", not(hasItem(original.toString()))));
        mvc.perform(get(PATH).param("cohortId", COURSE.toString()).headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].content_id", hasItem(original.toString())));
    }

    @Test
    @DisplayName("A6 / I4: el archivado que llega antes de la primera composicion la deja bloqueada")
    void archiveBeforeFirstCompositionBlocksIt() throws Exception {
        final UUID unborn = UUID.randomUUID();
        archived.handle(archivedEvent(unborn), null);
        entityManager.flush();
        final long version = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(composition(version).replace(challenge.toString(), unborn.toString())))
                .andExpect(status().isConflict());
    }

    private String archivedEvent(final UUID archivedChallenge) {
        return mapper.writeValueAsString(java.util.Map.of("event_id", UUID.randomUUID(),
                "event_type", "CHALLENGE_ARCHIVED", "event_version", 1, "organization_id", TestOrganizations.PRIMARY,
                "timestamp", Instant.now(),
                "producer", "tema-03-challenges-service", "payload", java.util.Map.of("challenge_id", archivedChallenge,
                        "archived_at", Instant.now(), "performed_by_user_id", AUTHOR)));
    }

    @Test
    @DisplayName("El banco es del curso: otro docente compone con la pregunta del colega, pero no con la de otro curso")
    void aColleagueComposesWithTheCourseBank() throws Exception {
        final long inCourse = bankQuestion(AUTHOR, COURSE).getLatestVersion().getId();
        final long inAnotherCourse = bankQuestion(AUTHOR, UUID.randomUUID()).getLatestVersion().getId();
        final UUID free = UUID.randomUUID();

        mvc.perform(post(PATH).headers(headers(OTHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(withCourse(free, inCourse))).andExpect(status().isCreated());
        mvc.perform(post(PATH).headers(headers(OTHER, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(withCourse(UUID.randomUUID(), inAnotherCourse))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Los usos de una pregunta del curso en un cuestionario de otro curso no se le muestran a un colega")
    void usesInAnotherCourseAreHiddenFromAColleague() throws Exception {
        final UUID otherCourse = UUID.randomUUID();
        when(courses.membershipOf(TestOrganizations.PRIMARY, otherCourse, AUTHOR))
                .thenReturn(Optional.of(new CohortMembership(otherCourse, CohortRole.PROFESSOR, true, true)));
        final ItemEntity question = bankQuestion(AUTHOR, COURSE);
        mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"challenge_id\":\"%s\",\"course_cohort_id\":\"%s\",\"items\":[{\"item_version_id\":%d,"
                        .formatted(UUID.randomUUID(), otherCourse, question.getLatestVersion().getId())
                        + "\"order\":1,\"points\":100}]}")).andExpect(status().isCreated());
        final String usages = ITEMS + "/" + question.getId() + "/contents";

        mvc.perform(get(usages).headers(headers(AUTHOR, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(usages).headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(ITEMS).param("cohortId", COURSE.toString()).headers(headers(OTHER, "PROFESSOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].used_in_contents").value(0));
    }

    @Test
    @DisplayName("Quien no es docente del curso recibe el mismo rechazo con una pregunta del curso, inexistente o dada de baja")
    void aStrangerCannotTellWhichQuestionsExist() throws Exception {
        final UUID stranger = UUID.randomUUID();
        final ItemEntity live = bankQuestion(AUTHOR, COURSE);
        final ItemEntity deleted = bankQuestion(AUTHOR, COURSE);
        deleted.markDeleted(Instant.now());
        items.saveAndFlush(deleted);

        final Set<String> answers = new HashSet<>();
        for (final long version : new long[] {live.getLatestVersion().getId(), deleted.getLatestVersion().getId(),
                999_999_999L}) {
            final var response = mvc.perform(post(PATH).headers(headers(stranger, "PROFESSOR"))
                            .contentType(MediaType.APPLICATION_JSON).content(withCourse(UUID.randomUUID(), version)))
                    .andExpect(status().isForbidden()).andReturn().getResponse();
            answers.add(mapper.readTree(response.getContentAsString()).path("message").asText()
                    .replaceAll("\\d+", "N"));
        }
        assertThat(answers).hasSize(1);
    }

    @Test
    @DisplayName("Un autor que dejo el curso no compone con la pregunta que escribio ahi")
    void anAuthorWhoLeftTheCourseCannotComposeWithItsQuestion() throws Exception {
        final long version = bankQuestion(AUTHOR, COURSE).getLatestVersion().getId();
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, AUTHOR)).thenReturn(Optional.empty());

        mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                .content(withoutCourse(UUID.randomUUID(), version))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Rectificar: lista por curso solo las versiones con intentos, de la mas nueva, para cualquier docente")
    void settledVersionsListOnlyAttemptedVersionsOfTheCourse() throws Exception {
        submit(original);
        final long copy = contents.findById(original).orElseThrow().getItems().getFirst().getItemVersion().getId();
        final String edited = mvc.perform(put(PATH + "/" + original).headers(headers(AUTHOR, "PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":" + composition(copy) + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final UUID second = UUID.fromString(mapper.readTree(edited).path("content_id").asText());

        mvc.perform(versions(OTHER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].content_id").value(original.toString()))
                .andExpect(jsonPath("$[0].version_number").value(1))
                .andExpect(jsonPath("$[0].attempts").value(1));

        submit(second);
        submit(second);
        mvc.perform(versions(OTHER, "PROFESSOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].content_id").value(second.toString()))
                .andExpect(jsonPath("$[0].version_number").value(2))
                .andExpect(jsonPath("$[0].attempts").value(2))
                .andExpect(jsonPath("$[1].content_id").value(original.toString()));
        membership(OTHER, CohortRole.GESTOR, true);
        mvc.perform(versions(OTHER, "GESTOR")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("Rectificar: quien no es docente del curso no lee sus versiones, y el curso es obligatorio")
    void settledVersionsAreDeniedOutsideTheCourse() throws Exception {
        submit(original);
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, OTHER)).thenReturn(Optional.empty());
        mvc.perform(versions(OTHER, "PROFESSOR")).andExpect(status().is4xxClientError());
        mvc.perform(get(SETTLED_VERSIONS).param("challenge_id", challenge.toString())
                .headers(headers(AUTHOR, "PROFESSOR"))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("H-63: restaurar la entrada Creacion devuelve sus puntajes aunque despues se editaron en su lugar")
    void restoreReturnsThePointsOfTheChosenEntry() throws Exception {
        final UUID twoQuestions = UUID.randomUUID();
        final long first = bankQuestion(AUTHOR, COURSE).getLatestVersion().getId();
        final long second = bankQuestion(AUTHOR, COURSE).getLatestVersion().getId();
        final String created = mvc.perform(post(PATH).headers(headers(AUTHOR, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + twoQuestions + "\",\"course_cohort_id\":\"" + COURSE
                                + "\",\"items\":[{\"item_version_id\":" + first + ",\"order\":1,\"points\":50},"
                                + "{\"item_version_id\":" + second + ",\"order\":2,\"points\":50}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        final UUID content = UUID.fromString(mapper.readTree(created).path("content_id").asText());
        final String historyOfTwo = mvc.perform(get(PATH + "/by-challenge/" + twoQuestions + "/history")
                        .headers(headers(AUTHOR, "PROFESSOR")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final long creation = mapper.readTree(historyOfTwo).get(0).path("id").asLong();

        // Edicion de puntajes: cambia la version en su lugar, como en la UI.
        final List<ContentItemEntity> copies = contents.findById(content).orElseThrow().getItems();
        final long copyOfFirst = copies.stream().filter(item -> item.getOrder() == 1).findFirst().orElseThrow()
                .getItemVersion().getId();
        final long copyOfSecond = copies.stream().filter(item -> item.getOrder() == 2).findFirst().orElseThrow()
                .getItemVersion().getId();
        mvc.perform(put(PATH + "/" + content + "/points").headers(headers(AUTHOR, "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"item_version_id\":" + copyOfFirst + ",\"points\":30},"
                                + "{\"item_version_id\":" + copyOfSecond + ",\"points\":70}]}"))
                .andExpect(status().isOk());

        final String restored = mvc.perform(post(PATH + "/by-challenge/" + twoQuestions + "/restore")
                        .headers(headers(AUTHOR, "PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_id\":\"" + content + "\",\"history_id\":" + creation + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        final UUID restoredContent = UUID.fromString(mapper.readTree(restored).path("content_id").asText());
        assertThat(contents.findById(restoredContent).orElseThrow().getItems())
                .extracting(ContentItemEntity::getPoints)
                .usingElementComparator(BigDecimal::compareTo)
                .containsOnly(new BigDecimal("50"));
    }

    private MockHttpServletRequestBuilder versions(final UUID user, final String role) {
        return get(SETTLED_VERSIONS).param("challenge_id", challenge.toString()).param("cohortId", COURSE.toString())
                .headers(headers(user, role));
    }

    private void submit(final UUID content) {
        final Instant now = Instant.now();
        evaluations.saveAndFlush(EvaluationEntity.builder().deliveryId(UUID.randomUUID()).contentId(content)
                .contentVersion(1).status(EvaluationStatus.FINAL).correction("DEFERRED")
                .grade(new BigDecimal("60.00")).createdAt(now).closedAt(now).build());
    }

    private ItemEntity bankQuestion(final UUID author, final UUID course) {
        final ItemEntity question = new ItemEntity(TestOrganizations.PRIMARY, author.toString(), Instant.now());
        question.setCourseCohortId(course);
        question.addVersion("Pregunta del banco", ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());
        return items.saveAndFlush(question);
    }

    private String composition(final long version) {
        return "{\"challenge_id\":\"%s\",\"course_cohort_id\":\"%s\","
                .formatted(challenge, COURSE) + "\"items\":[{\"item_version_id\":" + version + ",\"order\":1,\"points\":100}]}";
    }

    private static String withoutCourse(final UUID free, final long version) {
        return "{\"challenge_id\":\"%s\",\"items\":[{\"item_version_id\":%d,\"order\":1,\"points\":100}]}"
                .formatted(free, version);
    }

    private static String withCourse(final UUID free, final long version) {
        return "{\"challenge_id\":\"%s\",\"course_cohort_id\":\"%s\",\"items\":[{\"item_version_id\":%d,"
                .formatted(free, COURSE, version) + "\"order\":1,\"points\":100}]}";
    }

    private void membership(final UUID user, final CohortRole role, final boolean write) {
        when(courses.membershipOf(TestOrganizations.PRIMARY, COURSE, user)).thenReturn(Optional.of(new CohortMembership(COURSE, role, true, write)));
    }

    private static HttpHeaders headers(final UUID user, final String role) {
        final HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER);
        headers.add(IdentityHeaders.USER_ID, user.toString());
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
