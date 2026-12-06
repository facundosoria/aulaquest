package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU110 - Categorias del banco de preguntas, de punta a punta sobre H2: el ABM (CA1), la asignacion
 * sin version nueva (CA2), el filtro del listado (CA3), las categorias de cada fila (CA4), el borrado
 * (CA5) y que ningun profesor toque las categorias de otro (CA6), con los cinco escenarios BDD.
 */
@SpringBootTest
class ItemCategoriesIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String CATEGORIES = "/api/theoretical-challenge/item-categories";
    private static final String TEACHER = "24346398-7653-5e59-afb0-374377d207ff";
    private static final String OTHER = "f990ce68-60a6-594f-99bb-66b39a00192d";
    private static final String SIGNALS = "Angular moderno – signals";
    private static final String SUBJECTS = "Angular moderno – subjects";
    private static final String CODE = "$.code";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        cleanUp();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_category_links");
        jdbc.update("DELETE FROM teoricos.item_categories");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    // ---------- CA1: ABM ----------

    @Test
    @DisplayName("HU110 CA1 - crea, renombra y borra una categoria; el nombre se recorta")
    void createRenameAndDelete() throws Exception {
        final long id = createCategory(TEACHER, "  Signals  ");

        mockMvc.perform(as(get(CATEGORIES), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].name").value("Signals"))
                .andExpect(jsonPath("$[0].item_count").value(0));

        createItem(TEACHER, "Pregunta", List.of(id));
        mockMvc.perform(json(put(CATEGORIES + "/" + id), TEACHER, "{\"name\":\"Señales\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Señales"))
                .andExpect(jsonPath("$.item_count").value(1));

        mockMvc.perform(as(delete(CATEGORIES + "/" + id), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(CATEGORIES), TEACHER)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("HU110 CA1 - el nombre es obligatorio y va hasta 60 caracteres ya recortado")
    void nameIsValidated() throws Exception {
        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"   \"}")).andExpect(status().isBadRequest());
        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{}")).andExpect(status().isBadRequest());
        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"" + "x".repeat(61) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"  " + "x".repeat(60) + "  \"}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("HU110 Escenario 4 - un nombre repetido sin distinguir mayusculas da 409 y no crea nada")
    void duplicateNameIsConflict() throws Exception {
        createCategory(TEACHER, "Signals");

        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"signals\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(CODE).value("THEORY_ITEM_CATEGORY_NAME_TAKEN"));
        mockMvc.perform(as(get(CATEGORIES), TEACHER)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("HU110 CA1 - renombrar a un nombre de otra categoria da 409; a si misma con otras mayusculas no")
    void renameChecksOtherCategoriesOnly() throws Exception {
        createCategory(TEACHER, "Signals");
        final long subjects = createCategory(TEACHER, "Subjects");

        mockMvc.perform(json(put(CATEGORIES + "/" + subjects), TEACHER, "{\"name\":\"SIGNALS\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(json(put(CATEGORIES + "/" + subjects), TEACHER, "{\"name\":\"SUBJECTS\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU110 - un nombre borrado se puede volver a crear")
    void deletedNameCanBeReused() throws Exception {
        final long id = createCategory(TEACHER, "Signals");
        mockMvc.perform(as(delete(CATEGORIES + "/" + id), TEACHER)).andExpect(status().isNoContent());

        createCategory(TEACHER, "signals");
    }

    @Test
    @DisplayName("HU110 - el profesor tiene hasta 100 categorias: la 101 da 422")
    void authorLimitIs100() throws Exception {
        for (int i = 0; i < 100; i++) {
            createCategory(TEACHER, "C" + i);
        }
        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"C100\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath(CODE).value("THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.params.max").value(100));
    }

    // ---------- CA2 / Escenario 1: asignar ----------

    @Test
    @DisplayName("HU110 Escenario 1 / CA2 - una pregunta en dos categorias sale en las dos, no en Sin categoria, "
            + "y su version no cambia")
    void questionInTwoCategories() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        final long subjects = createCategory(TEACHER, SUBJECTS);
        final long item = createItem(TEACHER, "Que es un signal?", List.of());
        assertThat(itemIds(TEACHER, "uncategorized", "true")).containsExactly(item);

        mockMvc.perform(json(put(ITEMS + "/" + item + "/categories"), TEACHER,
                        "{\"category_ids\":[" + signals + "," + subjects + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value(SIGNALS));

        assertThat(itemIds(TEACHER, "categoryId", String.valueOf(signals))).containsExactly(item);
        assertThat(itemIds(TEACHER, "categoryId", String.valueOf(subjects))).containsExactly(item);
        assertThat(itemIds(TEACHER, "uncategorized", "true")).isEmpty();
        mockMvc.perform(as(get(ITEMS + "/" + item), TEACHER))
                .andExpect(jsonPath("$.version_number").value(1))
                .andExpect(jsonPath("$.total_versions").value(1))
                .andExpect(jsonPath("$.categories.length()").value(2));
    }

    @Test
    @DisplayName("HU110 CA2 - el alta acepta category_ids; las repetidas se toman una vez")
    void createWithCategories() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);

        final JsonNode created = objectMapper.readTree(mockMvc.perform(json(post(ITEMS), TEACHER,
                        itemBody("Con categoria", List.of(signals, signals))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());

        assertThat(created.get("categories")).hasSize(1);
        assertThat(created.get("categories").get(0).get("id").asLong()).isEqualTo(signals);
        mockMvc.perform(as(get(CATEGORIES), TEACHER)).andExpect(jsonPath("$[0].item_count").value(1));
    }

    @Test
    @DisplayName("HU110 CA2 - la lista vacia deja la pregunta sin categoria y volver a ponerla la reactiva")
    void emptyListUncategorizesAndReassignReactivates() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        final long item = createItem(TEACHER, "Pregunta", List.of(signals));

        assignCategories(TEACHER, item, "[]").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertThat(itemIds(TEACHER, "uncategorized", "true")).containsExactly(item);

        assignCategories(TEACHER, item, "[" + signals + "]").andExpect(status().isOk());
        assertThat(itemIds(TEACHER, "categoryId", String.valueOf(signals))).containsExactly(item);
    }

    @Test
    @DisplayName("HU110 CA2 - mas de 20 categorias distintas da 422 y no cambia nada")
    void itemLimitIs20() throws Exception {
        final List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            ids.add(createCategory(TEACHER, "C" + i));
        }
        final long item = createItem(TEACHER, "Pregunta", List.of(ids.getFirst()));

        assignCategories(TEACHER, item, ids.toString())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath(CODE).value("THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.params.max").value(20));
        mockMvc.perform(as(get(ITEMS + "/" + item), TEACHER)).andExpect(jsonPath("$.categories.length()").value(1));

        assignCategories(TEACHER, item, ids.subList(0, 20).toString()).andExpect(status().isOk());
    }

    @Test
    @DisplayName("HU110 - category_ids es obligatorio en la asignacion")
    void assignRequiresCategoryIds() throws Exception {
        final long item = createItem(TEACHER, "Pregunta", List.of());

        mockMvc.perform(json(put(ITEMS + "/" + item + "/categories"), TEACHER, "{}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- CA3 / Escenario 3: filtro ----------

    @Test
    @DisplayName("HU110 Escenario 3 / CA3 - de 30 preguntas, el filtro deja las 8 de la categoria y sin filtro "
            + "vuelven las 30")
    void filterByCategoryInComposer() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        for (int i = 0; i < 30; i++) {
            createItem(TEACHER, "Pregunta " + i, i < 8 ? List.of(signals) : List.of());
        }

        mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(signals)).param("size", "50"), TEACHER))
                .andExpect(jsonPath("$.total_elements").value(8))
                .andExpect(jsonPath("$.content[0].categories[0].name").value(SIGNALS));
        mockMvc.perform(as(get(ITEMS).param("size", "50"), TEACHER))
                .andExpect(jsonPath("$.total_elements").value(30));
        mockMvc.perform(as(get(ITEMS).param("uncategorized", "true").param("size", "50"), TEACHER))
                .andExpect(jsonPath("$.total_elements").value(22))
                .andExpect(jsonPath("$.content[0].categories.length()").value(0));
    }

    @Test
    @DisplayName("HU110 CA3 - el filtro por categoria se combina con type, q, sort y la paginacion")
    void filterCombinesWithExistingParams() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        final long first = createItem(TEACHER, "Signal uno", List.of(signals));
        final long second = createItem(TEACHER, "Signal dos", List.of(signals));
        createItem(TEACHER, "Signal tres sin categoria", List.of());

        final String body = mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(signals))
                        .param("type", "TRUE_FALSE").param("q", "signal").param("sort", "item_id,asc")
                        .param("page", "0").param("size", "1"), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2))
                .andExpect(jsonPath("$.total_pages").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).get("content").get(0).get("item_id").asLong()).isEqualTo(first);
        assertThat(itemIds(TEACHER, "categoryId", String.valueOf(signals))).containsExactlyInAnyOrder(first, second);
        mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(signals)).param("type", "NUMERIC"), TEACHER))
                .andExpect(jsonPath("$.total_elements").value(0));
    }

    @Test
    @DisplayName("HU110 CA3 - categoryId junto con uncategorized=true se contradicen: 400")
    void categoryAndUncategorizedTogetherIsBadRequest() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);

        mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(signals)).param("uncategorized", "true"),
                        TEACHER))
                .andExpect(status().isBadRequest());
    }

    // ---------- CA4: categorias de cada fila, en lote ----------

    @Test
    @DisplayName("HU110 CA4 - las categorias de la pagina se leen en lote: las consultas no crecen con las filas")
    void categoriesAreReadInBatch() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        final long subjects = createCategory(TEACHER, SUBJECTS);
        for (int i = 0; i < 3; i++) {
            createItem(TEACHER, "Pregunta " + i, List.of(signals, subjects));
        }
        final long small = statementsToList();
        for (int i = 3; i < 20; i++) {
            createItem(TEACHER, "Pregunta " + i, List.of(signals, subjects));
        }

        assertThat(statementsToList()).isEqualTo(small);
    }

    // ---------- CA5 / Escenario 2: borrar ----------

    @Test
    @DisplayName("HU110 Escenario 2 / CA5 - borrar la categoria deja la pregunta igual y en Sin categoria")
    void deletingCategoryKeepsQuestions() throws Exception {
        final long signals = createCategory(TEACHER, SIGNALS);
        final long subjects = createCategory(TEACHER, SUBJECTS);
        final long onlySubjects = createItem(TEACHER, "Solo subjects", List.of(subjects));
        final long both = createItem(TEACHER, "En las dos", List.of(signals, subjects));
        final String before = mockMvc.perform(as(get(ITEMS + "/" + onlySubjects), TEACHER))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(as(delete(CATEGORIES + "/" + subjects), TEACHER)).andExpect(status().isNoContent());

        final JsonNode after = objectMapper.readTree(mockMvc.perform(as(get(ITEMS + "/" + onlySubjects), TEACHER))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        final JsonNode previous = objectMapper.readTree(before);
        assertThat(after.get("item_version_id")).isEqualTo(previous.get("item_version_id"));
        assertThat(after.get("statement")).isEqualTo(previous.get("statement"));
        assertThat(after.get("payload")).isEqualTo(previous.get("payload"));
        assertThat(after.get("categories")).isEmpty();
        assertThat(itemIds(TEACHER, "uncategorized", "true")).containsExactly(onlySubjects);
        assertThat(itemIds(TEACHER, "categoryId", String.valueOf(signals))).containsExactly(both);
        mockMvc.perform(as(get(CATEGORIES), TEACHER))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(signals));
        mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(subjects)), TEACHER))
                .andExpect(status().isNotFound());
    }

    // ---------- CA6 / Escenario 5, con BAN-07: las categorias del banco del curso son de todos sus docentes ----------
    // Este test manda cohortId en cada pedido (banco del curso). Que sin cohortId no haya categorias lo prueba
    // CourseBankIntegrationTest.categoriesNeedACourse.

    @Test
    @DisplayName("BAN-07 HU110 CA6 - un docente ve las categorias del curso que creo un colega")
    void listIsPerCourse() throws Exception {
        createCategory(OTHER, "De B");

        mockMvc.perform(as(get(CATEGORIES), TEACHER)).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(as(get(CATEGORIES), OTHER)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("BAN-07 HU110 CA6 - el nombre de una categoria del curso no se repite aunque la cree otro docente")
    void namesArePerCourse() throws Exception {
        createCategory(OTHER, "Signals");

        mockMvc.perform(json(post(CATEGORIES), TEACHER, "{\"name\":\"signals\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(CODE).value("THEORY_ITEM_CATEGORY_NAME_TAKEN"));
    }

    @Test
    @DisplayName("BAN-07 HU110 CA6 - un colega del curso renombra y borra la categoria del curso")
    void aColleagueRenamesAndDeletesACourseCategory() throws Exception {
        final long shared = createCategory(OTHER, "De B");

        mockMvc.perform(json(put(CATEGORIES + "/" + shared), TEACHER, "{\"name\":\"Del curso\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(as(get(CATEGORIES), OTHER)).andExpect(jsonPath("$[0].name").value("Del curso"));
        mockMvc.perform(as(delete(CATEGORIES + "/" + shared), TEACHER)).andExpect(status().isNoContent());
        mockMvc.perform(as(get(CATEGORIES), OTHER)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("BAN-07 HU110 Escenario 5 - se asigna una categoria del curso de un colega; una inexistente da 404 "
            + "y no cambia nada")
    void aColleaguesCategoryCanBeAssigned() throws Exception {
        final long colleagues = createCategory(OTHER, "De B");
        final long own = createCategory(TEACHER, "Mia");
        final long item = createItem(TEACHER, "Pregunta", List.of(own));

        assignCategories(TEACHER, item, "[" + own + "," + colleagues + "]").andExpect(status().isOk());
        assignCategories(TEACHER, item, "[999999]").andExpect(status().isNotFound());

        mockMvc.perform(as(get(ITEMS + "/" + item), OTHER))
                .andExpect(jsonPath("$.categories.length()").value(2));
    }

    @Test
    @DisplayName("HU110 CA6 - el alta con una categoria inexistente da 404 y no crea la pregunta")
    void unknownCategoryOnCreateCreatesNothing() throws Exception {
        mockMvc.perform(json(post(ITEMS), TEACHER, itemBody("Pregunta", List.of(999999L))))
                .andExpect(status().isNotFound());
        assertThat(itemIds(TEACHER, "q", "Pregunta")).isEmpty();
    }

    @Test
    @DisplayName("BAN-07 HU110 Escenario 5 - se filtra por la categoria del curso de un colega; una inexistente da 404")
    void aColleaguesCategoryCanBeFiltered() throws Exception {
        final long colleagues = createCategory(OTHER, "De B");
        createItem(OTHER, "Pregunta de B", List.of(colleagues));

        mockMvc.perform(as(get(ITEMS).param("categoryId", String.valueOf(colleagues)), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1));
        mockMvc.perform(as(get(ITEMS).param("categoryId", "999999"), TEACHER))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("BAN-07 HU110 CA6 - un docente del curso categoriza la pregunta de un colega y deja de estar Sin categoria")
    void aColleaguesItemCanBeCategorized() throws Exception {
        final long own = createCategory(TEACHER, "Mia");
        final long colleaguesItem = createItem(OTHER, "Pregunta de B", List.of());

        assignCategories(TEACHER, colleaguesItem, "[" + own + "]").andExpect(status().isOk());
        assertThat(itemIds(OTHER, "uncategorized", "true")).isEmpty();
    }

    @Test
    @DisplayName("HU110 - las categorias son solo del profesor: un alumno recibe 403 y el profesor 200")
    void onlyProfessors() throws Exception {
        mockMvc.perform(get(CATEGORIES)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(get(CATEGORIES), TEACHER)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("H-02 - GET sin cohortId: la alumna recibe 403 y el docente 400 con cohortId obligatorio")
    void listWithoutCohortIdAuthorizesBeforeValidating() throws Exception {
        // mockMvc manda cohortId por defecto en cada pedido: este caso usa un MockMvc sin ese default.
        final MockMvc bare = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        bare.perform(get(CATEGORIES)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, TEACHER)
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden());
        bare.perform(as(get(CATEGORIES), TEACHER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("cohortId: es obligatorio"));
    }

    // ---------- helpers ----------

    private long statementsToList() throws Exception {
        final Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            mockMvc.perform(as(get(ITEMS).param("size", "50"), TEACHER))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].categories.length()").value(2));
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private List<Long> itemIds(final String teacher, final String param, final String value) throws Exception {
        final String body = mockMvc.perform(as(get(ITEMS).param(param, value).param("size", "50"), teacher))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final List<Long> ids = new ArrayList<>();
        objectMapper.readTree(body).get("content").forEach(row -> ids.add(row.get("item_id").asLong()));
        return ids;
    }

    @Test
    @DisplayName("BAN-07 HU110 - un colega crea una subcategoria, la renombra, se lista con su padre y no tiene hijas")
    void subcategoriesOverHttp() throws Exception {
        final long java = createCategory(OTHER, "Java");
        final String body = mockMvc.perform(json(post(CATEGORIES).param("parentId", String.valueOf(java)), TEACHER,
                        "{\"name\":\"Teoria\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parent_id").value(java))
                .andReturn().getResponse().getContentAsString();
        final long theory = objectMapper.readTree(body).get("id").asLong();

        mockMvc.perform(json(put(CATEGORIES + "/" + theory), OTHER, "{\"name\":\"Teoria basica\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parent_id").value((int) java));
        mockMvc.perform(as(get(CATEGORIES), TEACHER))
                .andExpect(jsonPath("$[?(@.id == " + theory + ")].parent_id").value((int) java));
        mockMvc.perform(json(post(CATEGORIES).param("parentId", String.valueOf(theory)), TEACHER, "{\"name\":\"Hoja\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath(CODE).value("THEORY_ITEM_CATEGORY_TOO_DEEP"));
        mockMvc.perform(json(post(CATEGORIES).param("parentId", "999999"), TEACHER, "{\"name\":\"Huerfana\"}"))
                .andExpect(status().isNotFound());
    }

    private long createCategory(final String teacher, final String name) throws Exception {
        final String body = mockMvc.perform(json(post(CATEGORIES), teacher,
                        objectMapper.writeValueAsString(Map.of("name", name))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private long createItem(final String teacher, final String statement, final List<Long> categoryIds)
            throws Exception {
        final String body = mockMvc.perform(json(post(ITEMS), teacher, itemBody(statement, categoryIds)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("item_id").asLong();
    }

    private ResultActions assignCategories(final String teacher, final long item, final String ids) throws Exception {
        return mockMvc.perform(json(put(ITEMS + "/" + item + "/categories"), teacher, "{\"category_ids\":" + ids + "}"));
    }

    private static String itemBody(final String statement, final List<Long> categoryIds) {
        return "{\"statement\":\"" + statement + "\",\"type\":\"" + ItemType.TRUE_FALSE
                + "\",\"payload\":{},\"criterion\":{\"correct_value\":true},\"category_ids\":"
                + categoryIds.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]")) + "}";
    }

    private static MockHttpServletRequestBuilder json(final MockHttpServletRequestBuilder builder,
                                                      final String teacher, final String body) {
        return as(builder, teacher).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder builder,
                                                    final String teacher) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
