package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortRole;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.G02Port;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU111 - Banco de preguntas por curso, de punta a punta sobre H2 y con Cursos (Tema 02) simulado: el
 * filtro del listado (CA1), que no se crea nada sin curso (CA2), que cada entrada carga en el curso
 * (CA3), que solo un docente del curso lo usa (CA4), que sin Cursos no se crea nada (CA5) y que editar
 * no cambia el curso (CA6), con los seis escenarios BDD.
 */
@SpringBootTest
class CourseBankIntegrationTest {
    @Test
    @DisplayName("BAN-01 HU111 - revocar pertenencia impide publicar, retirar y exportar personalmente")
    void revokedMembershipBlocksSharingAndExport() throws Exception {
        final long item = createItem(TEACHER, SO, "Revocada");
        mockMvc.perform(as(put(ITEMS + "/" + item + "/sharing"), TEACHER)).andExpect(status().isOk());
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(SO), eq(UUID.fromString(TEACHER))))
                .thenReturn(Optional.empty());
        mockMvc.perform(as(put(ITEMS + "/" + item + "/sharing"), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(delete(ITEMS + "/" + item + "/sharing"), TEACHER)).andExpect(status().isNotFound());
        mockMvc.perform(as(get(ITEMS + "/export").param("format", "json"), TEACHER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    @DisplayName("BAN-01 HU111 - solo lectura permite exportar pero no publicar ni retirar")
    void readOnlyMembershipBlocksSharing() throws Exception {
        final long item = createItem(TEACHER, SO, "Solo lectura");
        teaches(TEACHER, SO, CohortRole.PROFESSOR_READ_ONLY, false);
        mockMvc.perform(as(put(ITEMS + "/" + item + "/sharing"), TEACHER)).andExpect(status().isForbidden());
        mockMvc.perform(as(delete(ITEMS + "/" + item + "/sharing"), TEACHER)).andExpect(status().isForbidden());
        mockMvc.perform(as(get(ITEMS + "/export").param("format", "json"), TEACHER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    }

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String TEACHER = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER = "22222222-2222-2222-2222-222222222222";
    private static final UUID SO = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID PROG = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
    private static final String COHORT = "cohortId";
    private static final String NOT_UUID = "no-es-uuid";
    private static final String NOT_TEACHER = "cohortId: item.course.not_teacher";
    private static final String CSV = "type,statement,correct_value\nTRUE_FALSE,Desde archivo,true\n";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private G02Port courses;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        cleanUp();
        teaches(TEACHER, SO, CohortRole.PROFESSOR, true);
        teaches(TEACHER, PROG, CohortRole.PROFESSOR, true);
        teaches(OTHER, PROG, CohortRole.PROFESSOR, true);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_category_links");
        jdbc.update("DELETE FROM teoricos.item_categories");
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
        jdbc.update("DELETE FROM teoricos.saved_rubric_criterion");
        jdbc.update("DELETE FROM teoricos.saved_rubric_version");
        jdbc.update("DELETE FROM teoricos.saved_rubric");
        jdbc.update("DELETE FROM teoricos.saved_criterion_version");
        jdbc.update("DELETE FROM teoricos.saved_criterion");
    }

    // ---------- CA1: el banco del curso ----------

    @Test
    @DisplayName("HU111 CA1 Escenario 1 - el banco de cada curso muestra solo sus preguntas; sin curso, todas")
    void listIsPerCourse() throws Exception {
        final long so = createItem(TEACHER, SO, "De sistemas operativos");
        final long prog = createItem(TEACHER, PROG, "De programacion");

        assertThat(itemIds(SO)).containsExactly(so);
        assertThat(itemIds(PROG)).containsExactly(prog);
        mockMvc.perform(as(get(ITEMS), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(2));
        mockMvc.perform(as(get(ITEMS).param(COHORT, SO.toString()), TEACHER))
                .andExpect(jsonPath("$.content[0].course_cohort_id").value(SO.toString()));
    }

    @Test
    @DisplayName("HU111 CA1 Escenario 6 - el filtro por curso se combina con el de categoria")
    void courseCombinesWithCategory() throws Exception {
        final String body = mockMvc.perform(json(post("/api/theoretical-challenge/item-categories")
                                .param(COHORT, SO.toString()), TEACHER, "{\"name\":\"Procesos\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final long procesos = objectMapper.readTree(body).get("id").asLong();
        final long inCategory = createItem(TEACHER, SO, "Procesos en SO", procesos);
        createItem(TEACHER, SO, "Memoria en SO");
        createItem(TEACHER, PROG, "Procesos en programacion");

        final String rows = mockMvc.perform(as(get(ITEMS).param(COHORT, SO.toString())
                        .param("categoryId", String.valueOf(procesos)), TEACHER))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(ids(rows)).containsExactly(inCategory);
    }

    @Test
    @DisplayName("El banco del curso es de todos sus docentes: ven las preguntas que cargo cualquiera de ellos")
    void courseBankIsSharedByItsTeachers() throws Exception {
        final long mine = createItem(TEACHER, PROG, "Mia");
        final long other = createItem(OTHER, PROG, "De otro docente");

        assertThat(itemIds(PROG)).containsExactlyInAnyOrder(mine, other);
    }

    @Test
    @DisplayName("Sin curso el listado sigue siendo lo que escribio el profesor, no lo de otros docentes")
    void listingWithoutCourseIsTheAuthors() throws Exception {
        final long mine = createItem(TEACHER, PROG, "Mia");
        createItem(OTHER, PROG, "De otro docente");

        final String body = mockMvc.perform(as(get(ITEMS).param("size", "50"), TEACHER))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(ids(body)).containsExactly(mine);
    }

    @Test
    @DisplayName("Otro docente del curso lee, edita y da de baja la pregunta que escribio un colega")
    void aCourseTeacherReadsEditsAndDeletesAColleaguesItem() throws Exception {
        final long item = createItem(TEACHER, PROG, "Del colega");
        final String path = ITEMS + "/" + item;

        mockMvc.perform(as(get(path), OTHER)).andExpect(status().isOk());
        mockMvc.perform(as(get(path + "/contents"), OTHER)).andExpect(status().isOk());
        mockMvc.perform(json(put(path), OTHER, itemBody("Editada por otro")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2));
        mockMvc.perform(as(delete(path), OTHER))
                .andExpect(status().isNoContent());

        assertThat(itemIds(PROG)).isEmpty();
    }

    @Test
    @DisplayName("Quien no es docente del curso recibe el 404 de una pregunta que no existe, sin enterarse de que esta")
    void aStrangerGetsNotFound() throws Exception {
        final long item = createItem(TEACHER, SO, "Del curso SO");
        final String path = ITEMS + "/" + item;

        mockMvc.perform(as(get(path), OTHER)).andExpect(status().isNotFound());
        mockMvc.perform(json(put(path), OTHER, itemBody("Ajena"))).andExpect(status().isNotFound());
        mockMvc.perform(as(delete(path), OTHER))
                .andExpect(status().isNotFound());

        assertThat(itemIds(SO)).containsExactly(item);
    }

    @Test
    @DisplayName("Un docente de solo lectura lee la pregunta del curso pero no la edita ni la da de baja (403)")
    void aReadOnlyTeacherCannotChangeAColleaguesItem() throws Exception {
        final long item = createItem(TEACHER, PROG, "Del colega");
        teaches(OTHER, PROG, CohortRole.PROFESSOR_READ_ONLY, false);
        final String path = ITEMS + "/" + item;

        mockMvc.perform(as(get(path), OTHER)).andExpect(status().isOk());
        mockMvc.perform(json(put(path), OTHER, itemBody("Editada"))).andExpect(status().isForbidden());
        mockMvc.perform(as(delete(path), OTHER))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("BAN-07 HU110 - las categorias del curso son de todos sus docentes y Sin categoria es por curso")
    void courseCategoriesAreSharedByTheCourseTeachers() throws Exception {
        final String categories = "/api/theoretical-challenge/item-categories";
        final String body = mockMvc.perform(json(post(categories).param(COHORT, PROG.toString()), TEACHER,
                        "{\"name\":\"Recursion\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        final long recursion = objectMapper.readTree(body).get("id").asLong();
        final long tagged = createItem(TEACHER, PROG, "Etiquetada", recursion);
        final long untagged = createItem(OTHER, PROG, "Sin etiqueta");

        // Los dos docentes ven la categoria del curso en la lista, en la pregunta y en el filtro.
        for (final String teacher : List.of(TEACHER, OTHER)) {
            mockMvc.perform(as(get(categories).param(COHORT, PROG.toString()), teacher))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].name").value("Recursion"));
            mockMvc.perform(as(get(ITEMS + "/" + tagged), teacher))
                    .andExpect(jsonPath("$.categories[0].name").value("Recursion"));
            final String uncategorized = mockMvc.perform(as(get(ITEMS).param(COHORT, PROG.toString())
                            .param("uncategorized", "true"), teacher))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(ids(uncategorized)).containsExactly(untagged);
            final String inCategory = mockMvc.perform(as(get(ITEMS).param(COHORT, PROG.toString())
                            .param("categoryId", String.valueOf(recursion)), teacher))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(ids(inCategory)).containsExactly(tagged);
        }
        // Un colega la usa en una pregunta ajena del curso, la renombra y no puede repetir su nombre.
        mockMvc.perform(json(put(ITEMS + "/" + untagged + "/categories"), TEACHER,
                        "{\"category_ids\":[" + recursion + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Recursion"));
        mockMvc.perform(json(put(categories + "/" + recursion), OTHER, "{\"name\":\"Recursividad\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(json(post(categories).param(COHORT, PROG.toString()), OTHER, "{\"name\":\"recursividad\"}"))
                .andExpect(status().isConflict());
        // Otro curso no la ve ni la puede asignar; quien no es docente no la toca.
        final long inSo = createItem(TEACHER, SO, "De SO");
        mockMvc.perform(json(put(ITEMS + "/" + inSo + "/categories"), TEACHER, "{\"category_ids\":[" + recursion + "]}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(json(post(categories).param(COHORT, SO.toString()), OTHER, "{\"name\":\"Ajena\"}"))
                .andExpect(status().isForbidden());
        // Solo lectura la ve pero no la cambia; con escritura, un colega la borra para todos.
        teaches(OTHER, PROG, CohortRole.PROFESSOR_READ_ONLY, false);
        mockMvc.perform(as(get(categories).param(COHORT, PROG.toString()), OTHER)).andExpect(status().isOk());
        mockMvc.perform(as(delete(categories + "/" + recursion), OTHER)).andExpect(status().isForbidden());
        teaches(OTHER, PROG, CohortRole.PROFESSOR, true);
        mockMvc.perform(as(delete(categories + "/" + recursion), OTHER)).andExpect(status().isNoContent());
        final String afterDelete = mockMvc.perform(as(get(ITEMS).param(COHORT, PROG.toString())
                        .param("uncategorized", "true"), TEACHER))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(ids(afterDelete)).containsExactlyInAnyOrder(tagged, untagged);
    }

    @Test
    @DisplayName("BAN-07 HU110 - no hay categorias fuera de un curso: listar o crear sin cohortId da 400 y no crea nada")
    void categoriesNeedACourse() throws Exception {
        final String categories = "/api/theoretical-challenge/item-categories";
        mockMvc.perform(as(get(categories), TEACHER)).andExpect(status().isBadRequest());
        mockMvc.perform(json(post(categories), TEACHER, "{\"name\":\"Procesos\"}")).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.item_categories WHERE name = 'Procesos'",
                Integer.class)).isZero();
    }

    @Test
    @DisplayName("Editar o dar de baja una pregunta publicada la retira del catalogo, la haga el autor o un colega")
    void aColleaguesChangeWithdrawsThePublication() throws Exception {
        final long edited = sharedByOther();
        final long deleted = sharedByOther();

        mockMvc.perform(json(put(ITEMS + "/" + edited), TEACHER, itemBody("Corregida por un colega")))
                .andExpect(status().isOk());
        mockMvc.perform(as(delete(ITEMS + "/" + deleted), TEACHER)).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT sharing_id FROM teoricos.items WHERE id = ?", UUID.class, edited))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE id = ? AND deleted_at IS NOT NULL",
                Integer.class, deleted)).isEqualTo(1);
    }

    @Test
    @DisplayName("Un docente que ya no es del curso deja de ver y de editar lo que escribio ahi")
    void anAuthorWhoLeftTheCourseLosesTheItem() throws Exception {
        final long item = createItem(TEACHER, SO, "Mia");
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(SO), eq(UUID.fromString(TEACHER))))
                .thenReturn(Optional.empty());

        mockMvc.perform(as(get(ITEMS + "/" + item), TEACHER)).andExpect(status().isNotFound());
    }

    // ---------- CA2: nada fuera de un curso ----------

    @Test
    @DisplayName("HU111 CA2 Escenario 3 - el alta sin cohortId, o con uno que no es UUID, da 400 y no crea nada")
    void createNeedsCourse() throws Exception {
        mockMvc.perform(json(post(ITEMS), TEACHER, itemBody("Sin curso"))).andExpect(status().isBadRequest());
        mockMvc.perform(json(post(ITEMS).param(COHORT, NOT_UUID), TEACHER, itemBody("Mal curso")))
                .andExpect(status().isBadRequest());

        assertThat(countOf(TEACHER)).isZero();
    }

    @Test
    @DisplayName("HU111 CA2 Escenario 3 - la importacion sin cohortId, o con uno que no es UUID, da 400 y no crea nada")
    void fileImportNeedsCourse() throws Exception {
        mockMvc.perform(as(multipart(ITEMS + "/imports").file(csv()), TEACHER)).andExpect(status().isBadRequest());
        mockMvc.perform(as(multipart(ITEMS + "/imports").file(csv()).param(COHORT, NOT_UUID), TEACHER))
                .andExpect(status().isBadRequest());

        assertThat(countOf(TEACHER)).isZero();
    }

    @Test
    @DisplayName("HU111 CA2 Escenario 3 - la copia del catalogo sin cohortId, o con uno que no es UUID, da 400 y no copia")
    void marketplaceCopyNeedsCourse() throws Exception {
        final String copy = ITEMS + "/marketplace/" + sharedByOther() + "/copy";

        mockMvc.perform(as(post(copy), TEACHER)).andExpect(status().isBadRequest());
        mockMvc.perform(as(post(copy).param(COHORT, NOT_UUID), TEACHER)).andExpect(status().isBadRequest());

        assertThat(countOf(TEACHER)).isZero();
    }

    @Test
    @DisplayName("HU111 CA1 - filtrar por un cohortId que no es un UUID da 400")
    void listingCohortMustBeUuid() throws Exception {
        mockMvc.perform(as(get(ITEMS).param(COHORT, NOT_UUID), TEACHER)).andExpect(status().isBadRequest());
    }

    // ---------- CA3: cada entrada carga en el curso ----------

    @Test
    @DisplayName("HU111 CA3 Escenario 2 - la pregunta creada desde el curso queda en ese curso y no en otro")
    void createdItemStaysInCourse() throws Exception {
        final long created = createItem(TEACHER, SO, "Nueva");

        assertThat(itemIds(SO)).containsExactly(created);
        assertThat(itemIds(PROG)).isEmpty();
    }

    @Test
    @DisplayName("HU111 CA3 - la importacion desde archivo carga sus preguntas en el curso")
    void fileImportLoadsIntoCourse() throws Exception {
        mockMvc.perform(as(multipart(ITEMS + "/imports").file(csv()).param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added.length()").value(1));

        assertThat(itemIds(SO)).hasSize(1);
        assertThat(itemIds(PROG)).isEmpty();
    }

    @Test
    @DisplayName("HU111 CA3 - la copia del catalogo entra al banco del curso")
    void marketplaceCopyLoadsIntoCourse() throws Exception {
        final long shared = sharedByOther();

        final String body = mockMvc.perform(as(post(ITEMS + "/marketplace/" + shared + "/copy")
                        .param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(itemIds(SO)).containsExactly(objectMapper.readTree(body).get("item_id").asLong());
    }

    @Test
    @DisplayName("HU111 - la misma version del catalogo se copia una vez por curso: el doble clic no la repite")
    void marketplaceCopyIsPerCourse() throws Exception {
        final long shared = sharedByOther();
        final String copy = ITEMS + "/marketplace/" + shared + "/copy";

        final long inSo = itemId(mockMvc.perform(as(post(copy).param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isCreated()));
        mockMvc.perform(as(post(copy).param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(inSo));
        final long inProg = itemId(mockMvc.perform(as(post(copy).param(COHORT, PROG.toString()), TEACHER))
                .andExpect(status().isCreated()));

        assertThat(inProg).isNotEqualTo(inSo);
        assertThat(itemIds(SO)).containsExactly(inSo);
        assertThat(itemIds(PROG)).containsExactlyInAnyOrder(inProg, shared);
    }

    @Test
    @DisplayName("La copia del catalogo es del curso: si otro docente ya la copio ahi, recibe esa misma")
    void marketplaceCopyIsSharedByTheCourse() throws Exception {
        final long shared = sharedByOther();
        teaches(OTHER, SO, CohortRole.PROFESSOR, true);
        final String copy = ITEMS + "/marketplace/" + shared + "/copy";

        final long first = itemId(mockMvc.perform(as(post(copy).param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isCreated()));
        mockMvc.perform(as(post(copy).param(COHORT, SO.toString()), OTHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.item_id").value(first));
    }

    @Test
    @DisplayName("HU111 - una pregunta del generador ya importada en otro curso no se devuelve en este (400)")
    void generatedItemImportedInAnotherCourseIsRejected() throws Exception {
        final String origin = ",\"origin\":{\"generation_request_id\":\"" + UUID.randomUUID() + "\",\"position\":1}}";
        final String body = itemBody("Generada").replaceFirst("}$", origin);
        mockMvc.perform(json(post(ITEMS).param(COHORT, SO.toString()), TEACHER, body))
                .andExpect(status().isCreated());

        mockMvc.perform(json(post(ITEMS).param(COHORT, PROG.toString()), TEACHER, body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("origin.course_cohort_id: item.origin.course_mismatch"));
        assertThat(countOf(TEACHER)).isEqualTo(1);
        assertThat(itemIds(PROG)).isEmpty();
    }

    @Test
    @DisplayName("HU111 - la pregunta del generador de otro curso no se carga en este (400)")
    void generatedItemMustMatchCourse() throws Exception {
        final String origin = ",\"origin\":{\"generation_request_id\":\"" + UUID.randomUUID()
                + "\",\"position\":1,\"course_cohort_id\":\"" + PROG + "\"}}";
        final String body = itemBody("Generada").replaceFirst("}$", origin);

        mockMvc.perform(json(post(ITEMS).param(COHORT, SO.toString()), TEACHER, body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("origin.course_cohort_id: item.origin.course_mismatch"));
        assertThat(countOf(TEACHER)).isZero();
    }

    // ---------- CA4: solo un docente del curso ----------

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GESTOR", "PROFESSOR"})
    @DisplayName("#204 CA1-2: un gestor o profesor asignado administra preguntas de otros docentes del curso")
    void assignedStaffManageTheCourseBank(final String role) throws Exception {
        final long item = createItem(TEACHER, SO, "De otro docente");
        teaches(OTHER, SO, CohortRole.valueOf(role), true);

        mockMvc.perform(asRole(get(ITEMS).param(COHORT, SO.toString()), role))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].item_id").value(item));
        mockMvc.perform(asRole(get(ITEMS + "/" + item), role)).andExpect(status().isOk());
        mockMvc.perform(asRole(put(ITEMS + "/" + item), role)
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("Editada por el equipo")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version_number").value(2));
        mockMvc.perform(asRole(post(ITEMS).param(COHORT, SO.toString()), role)
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("Creada por el equipo")))
                .andExpect(status().isCreated());
        mockMvc.perform(asRole(multipart(ITEMS + "/imports").file(csv()).param(COHORT, SO.toString()), role))
                .andExpect(status().isOk()).andExpect(jsonPath("$.added.length()").value(1));
        mockMvc.perform(asRole(get(ITEMS + "/imports/template"), role)).andExpect(status().isOk());
        mockMvc.perform(asRole(get(ITEMS + "/export").param("format", "json")
                        .param(COHORT, SO.toString()), role)).andExpect(status().isOk());
        mockMvc.perform(asRole(delete(ITEMS + "/" + item), role)).andExpect(status().isNoContent());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"})
    @DisplayName("#204 CA3-6: sin asignacion, listar, crear e importar dan 403 sin escribir preguntas")
    void unassignedCallersCannotUseTheCourseBank(final String role) throws Exception {
        mockMvc.perform(asRole(get(ITEMS).param(COHORT, SO.toString()), role))
                .andExpect(status().isForbidden());
        mockMvc.perform(asRole(post(ITEMS).param(COHORT, SO.toString()), role)
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("No autorizada")))
                .andExpect(status().isForbidden());
        mockMvc.perform(asRole(multipart(ITEMS + "/imports").file(csv()).param(COHORT, SO.toString()), role))
                .andExpect(status().isForbidden());
        assertThat(countOf(OTHER)).isZero();
    }

    @Test
    @DisplayName("#204 CA4-6: un gestor pierde lectura, edicion y baja al retirarse su asignacion")
    void managerLosesAccessWhenMembershipIsRevoked() throws Exception {
        final long item = createItem(TEACHER, SO, "Protegida");
        teaches(OTHER, SO, CohortRole.GESTOR, true);
        mockMvc.perform(asRole(get(ITEMS + "/" + item), "GESTOR")).andExpect(status().isOk());
        when(courses.membershipOf(TestOrganizations.PRIMARY, SO, UUID.fromString(OTHER)))
                .thenReturn(Optional.empty());
        mockMvc.perform(asRole(get(ITEMS + "/" + item), "GESTOR")).andExpect(status().isNotFound());
        mockMvc.perform(asRole(put(ITEMS + "/" + item), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("Prohibida")))
                .andExpect(status().isNotFound());
        mockMvc.perform(asRole(delete(ITEMS + "/" + item), "GESTOR")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("#204: el gestor sin escritura ve el banco pero no crea, edita, elimina ni importa")
    void readOnlyManagerCannotWrite() throws Exception {
        final long item = createItem(TEACHER, SO, "Protegida");
        teaches(OTHER, SO, CohortRole.GESTOR, false);
        mockMvc.perform(asRole(get(ITEMS).param(COHORT, SO.toString()), "GESTOR")).andExpect(status().isOk());
        mockMvc.perform(asRole(put(ITEMS + "/" + item), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("Prohibida")))
                .andExpect(status().isForbidden());
        mockMvc.perform(asRole(delete(ITEMS + "/" + item), "GESTOR")).andExpect(status().isForbidden());
        mockMvc.perform(asRole(post(ITEMS).param(COHORT, SO.toString()), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content(itemBody("Prohibida")))
                .andExpect(status().isForbidden());
        mockMvc.perform(asRole(multipart(ITEMS + "/imports").file(csv()).param(COHORT, SO.toString()), "GESTOR"))
                .andExpect(status().isForbidden());
    }

    private static <B extends AbstractMockHttpServletRequestBuilder<B>> B asRole(final B builder, final String role) {
        return builder.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, OTHER).header(IdentityHeaders.USER_ROLES, role);
    }

    @Test
    @DisplayName("#204: un gestor asignado usa categorias, bibliotecas y copia del catalogo en su curso")
    void managerUsesTheRelatedBankOperations() throws Exception {
        teaches(OTHER, SO, CohortRole.GESTOR, true);
        final long item = createItem(TEACHER, SO, "Del curso");
        final String categories = "/api/theoretical-challenge/item-categories";
        final String category = mockMvc.perform(asRole(post(categories).param(COHORT, SO.toString()), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Del equipo\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        final long categoryId = objectMapper.readTree(category).get("id").asLong();
        mockMvc.perform(asRole(get(categories).param(COHORT, SO.toString()), "GESTOR")).andExpect(status().isOk());
        mockMvc.perform(asRole(put(ITEMS + "/" + item + "/categories"), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"category_ids\":[" + categoryId + "]}"))
                .andExpect(status().isOk());
        mockMvc.perform(asRole(put(categories + "/" + categoryId), "GESTOR")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renombrada\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(asRole(delete(categories + "/" + categoryId), "GESTOR")).andExpect(status().isNoContent());

        final String library = "/api/theoretical-challenge/courses/" + SO;
        mockMvc.perform(asRole(get(library + "/saved-criteria"), "GESTOR")).andExpect(status().isOk());
        mockMvc.perform(asRole(post(library + "/saved-criteria"), "GESTOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica el concepto\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(asRole(get(library + "/saved-rubrics"), "GESTOR")).andExpect(status().isOk());
        mockMvc.perform(asRole(post(library + "/saved-rubrics"), "GESTOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Rubrica\",\"general_instructions\":\"Explicar el concepto\"}"))
                .andExpect(status().isCreated());

        final long shared = sharedByOther();
        mockMvc.perform(asRole(get(ITEMS + "/marketplace"), "GESTOR")).andExpect(status().isOk());
        final long copied = itemId(mockMvc.perform(asRole(post(ITEMS + "/marketplace/" + shared + "/copy")
                        .param(COHORT, SO.toString()), "GESTOR")).andExpect(status().isCreated()));
        mockMvc.perform(asRole(put(ITEMS + "/" + copied + "/sharing"), "GESTOR")).andExpect(status().isOk());
        mockMvc.perform(asRole(delete(ITEMS + "/" + copied + "/sharing"), "GESTOR")).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("HU111 CA4 Escenario 4 - en un curso ajeno, listar y las tres entradas dan 403 y no crean nada")
    void foreignCourseIsForbidden() throws Exception {
        final long shared = sharedByOther();
        final String so = SO.toString();

        mockMvc.perform(as(get(ITEMS).param(COHORT, so), OTHER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(NOT_TEACHER));
        mockMvc.perform(json(post(ITEMS).param(COHORT, so), OTHER, itemBody("Ajena")))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(multipart(ITEMS + "/imports").file(csv()).param(COHORT, so), OTHER))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(post(ITEMS + "/marketplace/" + shared + "/copy").param(COHORT, so), OTHER))
                .andExpect(status().isForbidden());

        assertThat(countOf(OTHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU111 CA4 - un alumno del curso no es docente: 403")
    void studentIsNotTeacher() throws Exception {
        teaches(OTHER, SO, CohortRole.STUDENT, false);

        mockMvc.perform(as(get(ITEMS).param(COHORT, SO.toString()), OTHER)).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("HU111 CA4 - un profesor de solo lectura ve el banco del curso pero no le carga preguntas")
    void readOnlyProfessorCanOnlyRead() throws Exception {
        teaches(OTHER, SO, CohortRole.PROFESSOR_READ_ONLY, false);

        mockMvc.perform(as(get(ITEMS).param(COHORT, SO.toString()), OTHER)).andExpect(status().isOk());
        mockMvc.perform(json(post(ITEMS).param(COHORT, SO.toString()), OTHER, itemBody("Solo lectura")))
                .andExpect(status().isForbidden());
    }

    // ---------- CA5: sin Cursos no hay banco del curso ----------

    @Test
    @DisplayName("HU111 CA5 Escenario 5 - si Cursos no responde da 503 y no crea nada; el banco sin curso sigue")
    void coursesDownIsUnavailable() throws Exception {
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), any(), any()))
                .thenThrow(new CoursesUnavailableException(Duration.ofSeconds(30), null));

        mockMvc.perform(json(post(ITEMS).param(COHORT, SO.toString()), TEACHER, itemBody("Sin Cursos")))
                .andExpect(status().isServiceUnavailable());
        mockMvc.perform(as(get(ITEMS).param(COHORT, SO.toString()), TEACHER))
                .andExpect(status().isServiceUnavailable());
        mockMvc.perform(as(get(ITEMS), TEACHER)).andExpect(status().isOk());
        assertThat(countOf(TEACHER)).isZero();
    }

    // ---------- CA6: el curso no cambia ----------

    @Test
    @DisplayName("HU111 CA6 - editar una pregunta no le cambia el curso")
    void editKeepsCourse() throws Exception {
        final long item = createItem(TEACHER, SO, "Original");

        // Una sola version nueva, la del contenido editado: el curso no genera ninguna.
        mockMvc.perform(json(put(ITEMS + "/" + item), TEACHER, itemBody("Editada")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2));

        assertThat(itemIds(SO)).containsExactly(item);
        assertThat(jdbc.queryForObject("SELECT course_cohort_id FROM teoricos.items WHERE id = ?", UUID.class, item))
                .isEqualTo(SO);
    }

    private void teaches(final String user, final UUID cohort, final CohortRole role, final boolean canWrite) {
        when(courses.membershipOf(eq(TestOrganizations.PRIMARY), eq(cohort), eq(UUID.fromString(user))))
                .thenReturn(Optional.of(new CohortMembership(cohort, role, true, canWrite)));
    }

    /** Una pregunta de {@link #OTHER} en su curso, publicada en el catalogo. */
    private long sharedByOther() throws Exception {
        final long item = createItem(OTHER, PROG, "Publicada");
        mockMvc.perform(as(put(ITEMS + "/" + item + "/sharing"), OTHER)).andExpect(status().isOk());
        return item;
    }

    private long createItem(final String teacher, final UUID cohort, final String statement, final long... categories)
            throws Exception {
        String body = itemBody(statement);
        if (categories.length > 0) {
            body = body.replaceFirst("}$", ",\"category_ids\":[" + categories[0] + "]}");
        }
        final String response = mockMvc.perform(json(post(ITEMS).param(COHORT, cohort.toString()), teacher, body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("item_id").asLong();
    }

    private long itemId(final ResultActions created) throws Exception {
        return objectMapper.readTree(created.andReturn().getResponse().getContentAsString()).get("item_id").asLong();
    }

    private List<Long> itemIds(final UUID cohort) throws Exception {
        final String body = mockMvc.perform(as(get(ITEMS).param(COHORT, cohort.toString()).param("size", "50"), TEACHER))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return ids(body);
    }

    private List<Long> ids(final String page) {
        final List<Long> ids = new ArrayList<>();
        final JsonNode content = objectMapper.readTree(page).get("content");
        content.forEach(row -> ids.add(row.get("item_id").asLong()));
        return ids;
    }

    private Integer countOf(final String author) {
        return jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ?", Integer.class, author);
    }

    private static MockMultipartFile csv() {
        return new MockMultipartFile("file", "preguntas.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));
    }

    private static String itemBody(final String statement) {
        return "{\"statement\":\"" + statement + "\",\"type\":\"TRUE_FALSE\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true}}";
    }

    private static MockHttpServletRequestBuilder json(final MockHttpServletRequestBuilder builder,
                                                      final String teacher, final String body) {
        return as(builder, teacher).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static <B extends AbstractMockHttpServletRequestBuilder<B>> B as(final B builder, final String teacher) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, teacher)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
