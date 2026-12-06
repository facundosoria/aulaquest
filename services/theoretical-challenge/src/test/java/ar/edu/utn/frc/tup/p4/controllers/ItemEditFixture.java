package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.ComposedCopies;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU48 - Lo que repiten los tests HTTP de la edicion: crear y editar preguntas como el profesor,
 * componer, entregar como alumno, contar versiones y auditoria, y limpiar solo lo propio (la H2
 * es compartida entre contextos).
 */
final class ItemEditFixture {

    /** El path privado del servicio. */
    static final String BASE = "/api/theoretical-challenge";

    private static final String ENGINE = "engine-challenge-service";

    private final MockMvc mvc;
    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final String teacher;
    private final List<Long> bankItems = new ArrayList<>();
    private final List<UUID> challenges = new ArrayList<>();
    private final List<UUID> attempts = new ArrayList<>();

    /** El desafio del ultimo contenido compuesto, para abrir intentos sobre el. */
    private UUID lastChallenge;

    ItemEditFixture(final MockMvc mockMvc, final JdbcTemplate jdbcTemplate, final JsonMapper jsonMapper) {
        this(mockMvc, jdbcTemplate, jsonMapper, UUID.randomUUID().toString());
    }

    /**
     * HU51: un fixture con un profesor de id UUID, como los identifica la plataforma, para poder preguntarle a
     * Cursos por su pertenencia a una cohorte.
     *
     * @param mockMvc      el cliente HTTP
     * @param jdbcTemplate la base del test
     * @param jsonMapper   para leer las respuestas
     * @param teacherId    el profesor
     */
    ItemEditFixture(final MockMvc mockMvc, final JdbcTemplate jdbcTemplate, final JsonMapper jsonMapper,
                    final String teacherId) {
        this.mvc = mockMvc;
        this.jdbc = jdbcTemplate;
        this.mapper = jsonMapper;
        this.teacher = teacherId;
    }

    /**
     * El profesor del fixture.
     *
     * @return su id
     */
    String teacher() {
        return teacher;
    }

    /**
     * HU51: pide el impacto de una edicion como el profesor.
     *
     * @param itemId la pregunta
     * @param body   la edicion propuesta
     * @return el resultado, para verificarlo
     * @throws Exception si falla el pedido
     */
    ResultActions impact(final long itemId, final String body) throws Exception {
        return mvc.perform(asTeacher(post(BASE + "/items/" + itemId + "/impact")).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /**
     * HU51: los intentos siguientes se abren sobre este desafio, y su contenido se borra al limpiar. Sirve para un
     * contenido armado a mano en el test (uno anterior a HU50 que apunta a la misma pregunta que otro).
     *
     * @param challenge el desafio
     */
    void useChallenge(final UUID challenge) {
        challenges.add(challenge);
        lastChallenge = challenge;
    }

    /**
     * Da de alta una pregunta del banco.
     *
     * @param body el cuerpo del POST
     * @return el id de la pregunta
     * @throws Exception si falla el pedido
     */
    long create(final String body) throws Exception {
        final String response = mvc.perform(asTeacher(post(BASE + "/items")).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final long itemId = mapper.readTree(response).path("item_id").asLong();
        bankItems.add(itemId);
        return itemId;
    }

    /**
     * Edita una pregunta como su profesor.
     *
     * @param itemId la pregunta
     * @param body   el cuerpo del PUT
     * @return el resultado, para verificarlo
     * @throws Exception si falla el pedido
     */
    ResultActions edit(final long itemId, final String body) throws Exception {
        return mvc.perform(asTeacher(put(BASE + "/items/" + itemId)).contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /**
     * Compone un contenido de una sola pregunta, que vale 100.
     *
     * @param bankItemId la pregunta del banco
     * @return el id de la copia que uso el contenido (HU50)
     * @throws Exception si falla el pedido
     */
    long composeWith(final long bankItemId) throws Exception {
        return composeWith(bankItemId, null);
    }

    /**
     * HU51: compone un contenido de una sola pregunta en una cohorte de Cursos.
     *
     * @param bankItemId la pregunta del banco
     * @param cohort     la cohorte, o {@code null} para componer sin curso
     * @return el id de la copia que uso el contenido (HU50)
     * @throws Exception si falla el pedido
     */
    long composeWith(final long bankItemId, final UUID cohort) throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final long bankVersion = latestVersionOf(bankItemId);
        final String response = mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s", "course_cohort_id": %s,
                                 "items": [{"item_version_id": %d, "order": 1, "points": 100.00}]}
                                """.formatted(challenge, cohort == null ? "null" : "\"" + cohort + "\"", bankVersion)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final UUID contentId = UUID.fromString(mapper.readTree(response).path("content_id").asText());
        lastChallenge = challenge;
        final long copyVersion = ComposedCopies.versionIn(jdbc, contentId, bankVersion);
        return jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class, copyVersion);
    }

    /**
     * Compone un contenido de dos preguntas, que valen 50 cada una.
     *
     * @param first  la primera pregunta del banco
     * @param second la segunda pregunta del banco
     * @return el id de la copia de cada una (HU50), en el mismo orden
     * @throws Exception si falla el pedido
     */
    long[] composeWithTwo(final long first, final long second) throws Exception {
        final UUID challenge = UUID.randomUUID();
        challenges.add(challenge);
        final long firstVersion = latestVersionOf(first);
        final long secondVersion = latestVersionOf(second);
        final String response = mvc.perform(asTeacher(post(BASE + "/contents")).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challenge_id": "%s", "course_cohort_id": null,
                                 "items": [{"item_version_id": %d, "order": 1, "points": 50.00},
                                           {"item_version_id": %d, "order": 2, "points": 50.00}]}
                                """.formatted(challenge, firstVersion, secondVersion)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final UUID contentId = UUID.fromString(mapper.readTree(response).path("content_id").asText());
        lastChallenge = challenge;
        return new long[] {
            jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class,
                    ComposedCopies.versionIn(jdbc, contentId, firstVersion)),
            jdbc.queryForObject("SELECT item_id FROM teoricos.item_versions WHERE id = ?", Long.class,
                    ComposedCopies.versionIn(jdbc, contentId, secondVersion))};
    }

    /**
     * Un alumno abre un intento sobre el ultimo contenido compuesto, responde una pregunta y entrega.
     *
     * @param student      el alumno
     * @param versionId    la version que ve el alumno
     * @param responseJson su respuesta
     * @return el intento
     * @throws Exception si falla algun pedido
     */
    UUID submit(final String student, final long versionId, final String responseJson) throws Exception {
        return submitAnswers(student, """
                {"item_version_id": %d, "response": %s}""".formatted(versionId, responseJson));
    }

    /**
     * Un alumno abre un intento sobre el ultimo contenido compuesto, responde y entrega.
     *
     * @param student     el alumno
     * @param answersJson las respuestas, separadas por coma, tal como van dentro de {@code answers}
     * @return el intento
     * @throws Exception si falla algun pedido
     */
    UUID submitAnswers(final String student, final String answersJson) throws Exception {
        final UUID attempt = UUID.randomUUID();
        attempts.add(attempt);
        mvc.perform(TestOrganizations.withCorrectionRequestScope(post(BASE + "/attempts"))
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .param(TestOrganizations.ORGANIZATION_PARAM, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_SERVICE)
                        .header(IdentityHeaders.SERVICE_ID, ENGINE)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"attempt_id": "%s", "theoretical_challenge_id": "%s", "student_id": "%s", "correction_deadline_hours": 72}
                                """.formatted(attempt, lastChallenge, student)))
                .andExpect(status().isCreated());
        mvc.perform(asUser(get(BASE + "/attempts/" + attempt + "/student-view"), student, "STUDENT"))
                .andExpect(status().isOk());
        mvc.perform(asUser(put(BASE + "/attempts/" + attempt + "/draft"), student, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"answers": [%s]}
                                """.formatted(answersJson)))
                .andExpect(status().isOk());
        mvc.perform(asUser(post(BASE + "/attempts/" + attempt + "/submit"), student, "STUDENT"))
                .andExpect(status().isOk());
        return attempt;
    }

    /**
     * La nota guardada de un intento.
     *
     * @param attempt el intento
     * @return su nota
     */
    BigDecimal gradeOf(final UUID attempt) {
        return jdbc.queryForObject("SELECT grade FROM teoricos.evaluation WHERE delivery_id = ?",
                BigDecimal.class, attempt);
    }

    /**
     * La version vigente de una pregunta.
     *
     * @param itemId la pregunta
     * @return el id de su ultima version
     */
    long latestVersionOf(final long itemId) {
        return jdbc.queryForObject("SELECT id FROM teoricos.item_versions WHERE item_id = ? "
                + "ORDER BY version_number DESC LIMIT 1", Long.class, itemId);
    }

    /**
     * Cuantas versiones tiene una pregunta.
     *
     * @param itemId la pregunta
     * @return la cantidad de versiones
     */
    int versionsOf(final long itemId) {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.item_versions WHERE item_id = ?",
                Integer.class, itemId);
    }

    /**
     * Cuantas filas de auditoria tiene una pregunta.
     *
     * @param itemId la pregunta
     * @return la cantidad de filas en {@code item_audit}
     */
    int auditRowsOf(final long itemId) {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.item_audit WHERE item_id = ?",
                Integer.class, itemId);
    }

    /** Borra solo lo que creo este fixture. */
    void cleanUp() {
        for (final UUID attempt : attempts) {
            jdbc.update("DELETE FROM teoricos.evaluation_item WHERE evaluation_id IN "
                    + "(SELECT id FROM teoricos.evaluation WHERE delivery_id = ?)", attempt);
            jdbc.update("DELETE FROM teoricos.evaluation WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.draft_attempt WHERE delivery_id = ?", attempt);
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", attempt.toString());
        }
        for (final UUID challenge : challenges) {
            jdbc.update("DELETE FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString());
            jdbc.update("DELETE FROM teoricos.content_items WHERE content_id IN "
                    + "(SELECT id FROM teoricos.contents WHERE challenge_id = ?)", challenge);
            jdbc.update("DELETE FROM teoricos.contents WHERE challenge_id = ?", challenge);
            jdbc.update("DELETE FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge);
        }
        for (final Long itemId : bankItems) {
            jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE id = ? OR source_item_id = ?)", itemId, itemId);
            ComposedCopies.deleteCopiesOf(jdbc, itemId);
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id = ?", itemId);
            jdbc.update("DELETE FROM teoricos.items WHERE id = ?", itemId);
        }
    }

    MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return asUser(request, teacher, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asUser(final MockHttpServletRequestBuilder request,
                                                        final String userId, final String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, userId).header(IdentityHeaders.USER_ROLES, role);
    }
}
