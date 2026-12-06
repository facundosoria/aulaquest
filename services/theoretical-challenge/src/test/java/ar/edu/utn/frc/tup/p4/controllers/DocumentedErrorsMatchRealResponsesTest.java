package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.CommonErrorResponses;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * HU30, tarea 5 - Los errores comunes que documenta el contrato son los que devuelve el servicio.
 *
 * <p>La regla de negocio de la HU dice que "el contrato tiene que reflejar el comportamiento real del
 * servicio". {@code PublishedContractTest} revisa lo que dice el contrato; este test provoca de verdad
 * cada uno de los cinco errores, con la seguridad y la base reales, y compara la respuesta con el ejemplo
 * publicado en {@code components.responses}: el codigo, la frase del codigo, el mensaje y la forma del
 * cuerpo. Si alguien cambia un mensaje del servicio y no el contrato (o al reves), falla aca.</p>
 *
 * <p>Este test encontro un error real mientras se hacia la HU: el ejemplo del 422 se armaba con
 * {@code HttpStatus.UNPROCESSABLE_ENTITY}, que en Spring 7 esta deprecada y dice "Unprocessable Entity",
 * pero el servicio responde "Unprocessable Content" porque {@code ApiExceptionHandler} resuelve el codigo
 * con {@code HttpStatus.valueOf(422)}. Mirando solo el contrato no se podia ver.</p>
 */
@SpringBootTest
@Transactional
class DocumentedErrorsMatchRealResponsesTest {

    private static final String BASE = "/api/theoretical-challenge";
    private static final String DOCS = BASE + "/public/v3/api-docs";
    private static final String SWAGGER_UI = BASE + "/public/docs";
    private static final String TEACHER = "60a16264-861e-5513-bd54-1d3284363ea4";
    private static final String STUDENT = "7f32b2f5-cf51-5894-8bf0-57db156beaa2";

    /** Los campos de ErrorApi, ni uno mas ni uno menos. */
    private static final Set<String> ERROR_API_FIELDS = Set.of("type", "title", "status", "detail", "instance", "code", "params",
            "errors", "timestamp", "error", "message");

    @Autowired private WebApplicationContext context;
    @Autowired private ItemRepository items;
    @Autowired private ContentRepository contents;
    @Autowired private DraftAttemptRepository drafts;

    private final JsonMapper mapper = JsonMapper.builder().build();
    private MockMvc mvc;
    private JsonNode documented;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final String api = mvc.perform(get(DOCS)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        documented = mapper.readTree(api).path("components").path("responses");
    }

    @Test
    @DisplayName("HU30 tarea 5: el 401 real es el documentado (sin identidad del gateway)")
    void hu30Task5UnauthorizedMatchesTheContract() throws Exception {
        final MvcResult result = mvc.perform(get(BASE + "/items")).andReturn();

        assertMatchesTheContract(CommonErrorResponses.UNAUTHORIZED, result);
    }

    @Test
    @DisplayName("HU30 tarea 5: el 403 real es el documentado (un alumno en el banco de items)")
    void hu30Task5ForbiddenMatchesTheContract() throws Exception {
        final MvcResult result = mvc.perform(asStudent(get(BASE + "/items"))).andReturn();

        assertMatchesTheContract(CommonErrorResponses.FORBIDDEN, result);
    }

    @Test
    @DisplayName("HU30 tarea 5: el 404 real es el documentado (el resultado de un intento que no existe)")
    void hu30Task5NotFoundMatchesTheContract() throws Exception {
        final MvcResult result = mvc.perform(asStudent(get(BASE + "/attempts/" + UUID.randomUUID() + "/result")))
                .andReturn();

        assertMatchesTheContract(CommonErrorResponses.NOT_FOUND, result);
    }

    @Test
    @DisplayName("HU30 tarea 5: el 409 real es el documentado (guardar el borrador de un intento ya entregado)")
    void hu30Task5ConflictMatchesTheContract() throws Exception {
        final UUID attempt = submittedAttempt();

        final MvcResult result = mvc.perform(asStudent(put(BASE + "/attempts/" + attempt + "/draft"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"answers\":[]}")).andReturn();

        assertMatchesTheContract(CommonErrorResponses.CONFLICT, result);
    }

    @Test
    @DisplayName("HU30 tarea 5: el 422 real es el documentado (dar de alta una pregunta de un tipo diferido)")
    void hu30Task5UnprocessableMatchesTheContract() throws Exception {
        final MvcResult result = mvc.perform(asTeacher(post(BASE + "/items")).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"type": "CONVERSATION", "statement": "Que opinas del patron adaptador",
                         "payload": {"instructions": "Debati con tu companero"}, "criterion": {}}
                        """)).andReturn();

        assertMatchesTheContract(CommonErrorResponses.UNPROCESSABLE, result);
    }

    @Test
    @DisplayName("HU30 tarea 5: los cinco ejemplos cubren cinco codigos distintos, en el orden de la HU")
    void hu30Task5TheFiveExamplesAreTheFiveCodesOfTheStory() {
        final List<Integer> codes = List.of(CommonErrorResponses.UNAUTHORIZED, CommonErrorResponses.FORBIDDEN,
                        CommonErrorResponses.NOT_FOUND, CommonErrorResponses.CONFLICT, CommonErrorResponses.UNPROCESSABLE)
                .stream().map(name -> example(name).path("status").asInt()).toList();

        assertThat(codes).containsExactly(401, 403, 404, 409, 422);
    }

    @Test
    @DisplayName("HU30 tarea 2: Swagger UI local responde sin identidad en la ruta que dice el README")
    void hu30Task2LocalSwaggerUiIsPublic() throws Exception {
        final int status = mvc.perform(get(SWAGGER_UI)).andReturn().getResponse().getStatus();

        assertThat(status).as("La ruta del README no puede pedir identidad ni no existir")
                .isBetween(200, 399);
    }

    // ---------------------------------------------------------------- apoyo

    /**
     * Compara la respuesta real con el ejemplo publicado del componente.
     *
     * <p>No compara {@code timestamp}: el del ejemplo es fijo a proposito, para que el contrato no cambie
     * en cada regeneracion. De ese campo se exige que sea un instante ISO-8601 valido.</p>
     */
    private void assertMatchesTheContract(final String component, final MvcResult result) throws Exception {
        final JsonNode example = example(component);
        final JsonNode body = mapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));

        assertThat(result.getResponse().getStatus()).as("codigo de " + component)
                .isEqualTo(example.path("status").asInt());
        assertThat(result.getResponse().getContentType()).as("tipo de " + component)
                .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(fieldsOf(body)).as("forma de ErrorApi en " + component).isEqualTo(ERROR_API_FIELDS);
        assertThat(body.path("status").asInt()).isEqualTo(example.path("status").asInt());
        assertThat(body.path("error").asString("")).as("frase de " + component)
                .isEqualTo(example.path("error").asString(""));
        assertThat(body.path("message").asString("")).as("mensaje de " + component)
                .isEqualTo(example.path("message").asString(""));
        assertThat(body.path("code").asString("")).as("code de " + component)
                .isEqualTo(example.path("code").asString(""));
        assertThat(body.path("detail").asString("")).as("detail de " + component)
                .isEqualTo(body.path("message").asString(""));
        assertThat(body.path("params").isObject()).as("params de " + component).isTrue();
        assertThat(body.path("errors").isArray()).as("errors de " + component).isTrue();
        assertThat(Instant.parse(body.path("timestamp").asString(""))).isNotNull();
    }

    private JsonNode example(final String component) {
        return documented.path(component).path("content").path(MediaType.APPLICATION_PROBLEM_JSON_VALUE).path("example");
    }

    private static Set<String> fieldsOf(final JsonNode body) {
        return new TreeSet<>(body.propertyNames());
    }

    /** Un intento de una pregunta verdadero o falso, entregado por HTTP como lo haria el alumno. */
    private UUID submittedAttempt() throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("El puerto 80 es HTTP", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final var version = items.saveAndFlush(item).getLatestVersion();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), TEACHER, now);
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.addItem(version, 1, new BigDecimal("100.00"));
        contents.saveAndFlush(content);
        final UUID attempt = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(content.getId())
                .studentId(STUDENT).answers("[{\"item_version_id\":" + version.getId() + ",\"response\":{\"value\":true}}]")
                .closed(false).createdAt(now).updatedAt(now).build());
        final int submitted = mvc.perform(asStudent(post(BASE + "/attempts/" + attempt + "/submit")))
                .andReturn().getResponse().getStatus();
        assertThat(submitted).as("la entrega previa al 409").isEqualTo(200);
        return attempt;
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private static MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
