package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU89 - El catalogo de preguntas entre profesores sobre H2: publicar, retirar, buscar y copiar.
 *
 * <p>Los autores de este test son unicos, asi que el catalogo se filtra por autor para no
 * depender de lo que hayan publicado otros tests en la misma H2.</p>
 */
@SpringBootTest
class ItemMarketplaceIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String MARKETPLACE = ITEMS + "/marketplace";

    private static final String MULTIPLE_CHOICE = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": 0}}
            """;
    private static final String TRUE_FALSE = """
            {"type": "TRUE_FALSE", "statement": "%s", "payload": {}, "criterion": {"correct_value": true}}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;

    private final String author = UUID.randomUUID().toString();
    private final String colleague = UUID.randomUUID().toString();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        for (final String owner : List.of(author, colleague)) {
            jdbc.update("DELETE FROM teoricos.item_audit WHERE author_id = ?", owner);
        }
        // Las copias del catalogo apuntan a la pregunta publicada: se borran antes.
        for (final String owner : List.of(colleague, author)) {
            jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = ?)", owner);
            jdbc.update("DELETE FROM teoricos.items WHERE author_id = ?", owner);
        }
    }

    @Test
    @DisplayName("HU89 CA6 - el autor publica y retira su pregunta; publicar dos veces no cambia la publicacion")
    void theAuthorSharesAndWithdraws() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Que lenguaje compila a bytecode?"));

        final JsonNode first = body(share(author, item).andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(item)));
        final JsonNode again = body(share(author, item).andExpect(status().isOk()));
        assertThat(again.path("sharing_id").asString()).isEqualTo(first.path("sharing_id").asString());
        assertThat(again.path("shared_at").asString()).isEqualTo(first.path("shared_at").asString());
        catalogOf(author).andExpect(jsonPath("$.total_elements").value(1));

        mvc.perform(asProfessor(author, delete(ITEMS + "/" + item + "/sharing"))).andExpect(status().isNoContent());
        mvc.perform(asProfessor(author, delete(ITEMS + "/" + item + "/sharing"))).andExpect(status().isNoContent());
        catalogOf(author).andExpect(jsonPath("$.total_elements").value(0));

        final JsonNode republished = body(share(author, item).andExpect(status().isOk()));
        assertThat(republished.path("sharing_id").asString()).as("volver a publicar es otra publicacion")
                .isNotEqualTo(first.path("sharing_id").asString());
    }

    @Test
    @DisplayName("HU89 CA6 (HU11, D8) - otro profesor no publica ni retira una pregunta ajena: 404; un alumno: 403")
    void onlyTheAuthorShares() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Ajena"));

        share(colleague, item).andExpect(status().isNotFound());
        mvc.perform(asProfessor(colleague, delete(ITEMS + "/" + item + "/sharing"))).andExpect(status().isNotFound());
        mvc.perform(asStudent(put(ITEMS + "/" + item + "/sharing"))).andExpect(status().isForbidden());
        mvc.perform(asStudent(get(MARKETPLACE))).andExpect(status().isForbidden());
        catalogOf(author).andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    @DisplayName("HU89 - editar o dar de baja una pregunta publicada la saca del catalogo")
    void editingOrDeletingWithdraws() throws Exception {
        final long edited = create(author, MULTIPLE_CHOICE.formatted("Version 1"));
        final long deleted = create(author, MULTIPLE_CHOICE.formatted("Se da de baja"));
        share(author, edited).andExpect(status().isOk());
        share(author, deleted).andExpect(status().isOk());

        mvc.perform(asProfessor(author, put(ITEMS + "/" + edited)).contentType(MediaType.APPLICATION_JSON)
                .content(MULTIPLE_CHOICE.formatted("Version 2"))).andExpect(status().isOk());
        mvc.perform(asProfessor(author, delete(ITEMS + "/" + deleted))).andExpect(status().isNoContent());

        catalogOf(author).andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    @DisplayName("HU89 CA7 - el catalogo lista lo publicado de la publicacion mas nueva a la mas vieja, filtra por "
            + "tipo, texto y autor, y nunca trae la clave")
    void theCatalogFiltersAndHidesTheKeys() throws Exception {
        final long older = create(author, MULTIPLE_CHOICE.formatted("Que lenguaje compila a bytecode?"));
        final long newer = create(author, TRUE_FALSE.formatted("Java es compilado"));
        create(author, MULTIPLE_CHOICE.formatted("No publicada"));
        share(author, older).andExpect(status().isOk());
        share(author, newer).andExpect(status().isOk());

        final String page = catalogOf(author).andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.content[0].item_id").value(newer))
                .andExpect(jsonPath("$.content[1].item_id").value(older))
                .andExpect(jsonPath("$.content[1].author_id").value(author))
                .andExpect(jsonPath("$.content[1].payload.options.length()").value(3))
                .andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain("criterion", "correct_index", "correct_value");

        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("author", author).param("type", "TRUE_FALSE")))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].item_id").value(newer));
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("author", author).param("q", "BYTECODE")))
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].item_id").value(older));
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("author", author).param("size", "1")))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.total_pages").value(2));
    }

    @Test
    @DisplayName("HU89 CA7 - un filtro invalido es 400")
    void anInvalidFilterIsABadRequest() throws Exception {
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("size", "101"))).andExpect(status().isBadRequest());
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("size", "0"))).andExpect(status().isBadRequest());
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("page", "-1"))).andExpect(status().isBadRequest());
        mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("type", "NOT_A_TYPE")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("HU89 CA8 - copiar deja una pregunta independiente en el banco de quien copia; copiar otra vez "
            + "devuelve la misma")
    void copyingLeavesAnIndependentQuestion() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Que lenguaje compila a bytecode?"));
        share(author, item).andExpect(status().isOk());

        final JsonNode copy = body(mvc.perform(asProfessor(colleague, post(MARKETPLACE + "/" + item + "/copy")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.author_id").value(colleague))
                .andExpect(jsonPath("$.statement").value("Que lenguaje compila a bytecode?"))
                .andExpect(jsonPath("$.criterion.correct_index").value(0)));
        final long copied = copy.path("item_id").asLong();
        assertThat(copied).isNotEqualTo(item);

        mvc.perform(asProfessor(colleague, post(MARKETPLACE + "/" + item + "/copy"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(copied));
        mvc.perform(asProfessor(colleague, get(ITEMS))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].item_id", hasItem((int) copied)));
        assertThat(jdbc.queryForMap("SELECT marketplace_source_item_id, source_item_id FROM teoricos.items "
                + "WHERE id = ?", copied))
                .containsEntry("MARKETPLACE_SOURCE_ITEM_ID", item)
                .as("es del banco, no la copia de un contenido").containsEntry("SOURCE_ITEM_ID", null);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_audit WHERE author_id = ? "
                + "AND operation = 'CREATE'", Integer.class, colleague)).isEqualTo(1);

        mvc.perform(asProfessor(colleague, put(ITEMS + "/" + copied)).contentType(MediaType.APPLICATION_JSON)
                .content(MULTIPLE_CHOICE.formatted("Editada por el colega"))).andExpect(status().isOk());
        mvc.perform(asProfessor(author, get(ITEMS + "/" + item))).andExpect(status().isOk())
                .andExpect(jsonPath("$.statement").value("Que lenguaje compila a bytecode?"))
                .andExpect(jsonPath("$.total_versions").value(1));
    }

    @Test
    @DisplayName("HU89 CA8 - una pregunta no publicada o retirada no se copia: 404; las copias ya hechas siguen")
    void anUnsharedQuestionIsNotCopied() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Se retira"));
        mvc.perform(asProfessor(colleague, post(MARKETPLACE + "/" + item + "/copy"))).andExpect(status().isNotFound());

        share(author, item).andExpect(status().isOk());
        final long copied = body(mvc.perform(asProfessor(colleague, post(MARKETPLACE + "/" + item + "/copy")))
                .andExpect(status().isCreated())).path("item_id").asLong();
        mvc.perform(asProfessor(author, delete(ITEMS + "/" + item + "/sharing"))).andExpect(status().isNoContent());

        mvc.perform(asProfessor(colleague, post(MARKETPLACE + "/" + item + "/copy"))).andExpect(status().isNotFound());
        mvc.perform(asProfessor(colleague, get(ITEMS + "/" + copied))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU89 - el listado trae sharing_id y shared_at de una pregunta publicada y null en una no publicada")
    void listingBringsSharingStatusForPublishedAndNullForUnpublished() throws Exception {
        final long published = create(author, MULTIPLE_CHOICE.formatted("Pregunta compartida en el banco"));
        final long unpublished = create(author, TRUE_FALSE.formatted("Pregunta no compartida"));

        final JsonNode shareResult = body(share(author, published).andExpect(status().isOk()));
        final String expectedSharingId = shareResult.path("sharing_id").asString();
        final String expectedSharedAt = shareResult.path("shared_at").asString();

        final JsonNode page = body(mvc.perform(asProfessor(author, get(ITEMS))).andExpect(status().isOk()));
        final JsonNode publishedRow = findItemRow(page, published);
        final JsonNode unpublishedRow = findItemRow(page, unpublished);

        assertThat(publishedRow).isNotNull();
        assertThat(publishedRow.path("sharing_id").asString()).isEqualTo(expectedSharingId);
        assertThat(publishedRow.path("shared_at").asString()).isEqualTo(expectedSharedAt);

        assertThat(unpublishedRow).isNotNull();
        assertThat(unpublishedRow.path("sharing_id").isNull()).isTrue();
        assertThat(unpublishedRow.path("shared_at").isNull()).isTrue();
    }

    @Test
    @DisplayName("HU89 - GET /items/{id} trae sharing_id y shared_at de una pregunta publicada y null en una no publicada")
    void detailBringsSharingStatusForPublishedAndNullForUnpublished() throws Exception {
        final long published = create(author, MULTIPLE_CHOICE.formatted("Detalle pregunta compartida"));
        final long unpublished = create(author, TRUE_FALSE.formatted("Detalle pregunta no compartida"));

        final JsonNode shareResult = body(share(author, published).andExpect(status().isOk()));
        final String expectedSharingId = shareResult.path("sharing_id").asString();
        final String expectedSharedAt = shareResult.path("shared_at").asString();

        final JsonNode publishedDetail = body(mvc.perform(asProfessor(author, get(ITEMS + "/" + published)))
                .andExpect(status().isOk()));
        assertThat(publishedDetail.path("sharing_id").asString()).isEqualTo(expectedSharingId);
        assertThat(publishedDetail.path("shared_at").asString()).isEqualTo(expectedSharedAt);

        final JsonNode unpublishedDetail = body(mvc.perform(asProfessor(author, get(ITEMS + "/" + unpublished)))
                .andExpect(status().isOk()));
        assertThat(unpublishedDetail.path("sharing_id").isNull()).isTrue();
        assertThat(unpublishedDetail.path("shared_at").isNull()).isTrue();
    }

    @Test
    @DisplayName("HU89 - despues de PUT /items/{id} sobre una publicada vienen en null sharing_id y shared_at")
    void updatingPublishedItemReturnsNullSharingFields() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Publicada antes de editar"));
        share(author, item).andExpect(status().isOk());

        final JsonNode updatedResponse = body(mvc.perform(asProfessor(author, put(ITEMS + "/" + item))
                .contentType(MediaType.APPLICATION_JSON)
                .content(MULTIPLE_CHOICE.formatted("Publicada luego de editar"))).andExpect(status().isOk()));
        assertThat(updatedResponse.path("sharing_id").isNull()).isTrue();
        assertThat(updatedResponse.path("shared_at").isNull()).isTrue();

        final JsonNode detailAfterUpdate = body(mvc.perform(asProfessor(author, get(ITEMS + "/" + item)))
                .andExpect(status().isOk()));
        assertThat(detailAfterUpdate.path("sharing_id").isNull()).isTrue();
        assertThat(detailAfterUpdate.path("shared_at").isNull()).isTrue();

        final JsonNode page = body(mvc.perform(asProfessor(author, get(ITEMS))).andExpect(status().isOk()));
        final JsonNode row = findItemRow(page, item);
        assertThat(row).isNotNull();
        assertThat(row.path("sharing_id").isNull()).isTrue();
        assertThat(row.path("shared_at").isNull()).isTrue();
    }

    @Test
    @DisplayName("HU89 - DELETE /items/{id}/sharing devuelve sharing_id y shared_at en null en el listado y el detalle")
    void withdrawingBringsNullSharingFieldsBackToListingAndDetail() throws Exception {
        final long item = create(author, MULTIPLE_CHOICE.formatted("Pregunta que se retira del catalogo"));
        share(author, item).andExpect(status().isOk());

        mvc.perform(asProfessor(author, delete(ITEMS + "/" + item + "/sharing"))).andExpect(status().isNoContent());

        final JsonNode detail = body(mvc.perform(asProfessor(author, get(ITEMS + "/" + item)))
                .andExpect(status().isOk()));
        assertThat(detail.path("sharing_id").isNull()).isTrue();
        assertThat(detail.path("shared_at").isNull()).isTrue();

        final JsonNode page = body(mvc.perform(asProfessor(author, get(ITEMS))).andExpect(status().isOk()));
        final JsonNode row = findItemRow(page, item);
        assertThat(row).isNotNull();
        assertThat(row.path("sharing_id").isNull()).isTrue();
        assertThat(row.path("shared_at").isNull()).isTrue();
    }

    private static JsonNode findItemRow(final JsonNode page, final long itemId) {
        for (final JsonNode row : page.path("content")) {
            if (row.path("item_id").asLong() == itemId) {
                return row;
            }
        }
        return null;
    }

    private long create(final String professor, final String body) throws Exception {
        return body(mvc.perform(asProfessor(professor, post(ITEMS)).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isCreated())).path("item_id").asLong();
    }

    private ResultActions share(final String professor, final long item) throws Exception {
        return mvc.perform(asProfessor(professor, put(ITEMS + "/" + item + "/sharing")));
    }

    private ResultActions catalogOf(final String publisher) throws Exception {
        return mvc.perform(asProfessor(colleague, get(MARKETPLACE).param("author", publisher)));
    }

    private JsonNode body(final ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static MockHttpServletRequestBuilder asProfessor(final String id,
                                                             final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, id).header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockHttpServletRequestBuilder asStudent(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf").header(IdentityHeaders.USER_ROLES, "STUDENT");
    }
}
