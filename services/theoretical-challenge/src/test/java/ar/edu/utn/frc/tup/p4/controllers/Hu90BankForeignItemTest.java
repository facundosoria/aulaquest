package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.CourseGuardStubs;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU90 - Escenario 3, reescrito para el banco por D-HU90-1: un profesor que pide la clave de
 * correccion de un item ajeno recibe el mismo 404 que con un id inexistente, asi que no se entera
 * de si el id existe (HU11, D8). El resto del servicio responde 403 a un recurso ajeno (D8).
 *
 * <p>Se prueba en los dos sentidos (HU18-CA3): el dueno ve la clave y el ajeno no.</p>
 */
@SpringBootTest
class Hu90BankForeignItemTest {

    private static final String ITEMS_URL = "/api/theoretical-challenge/items/";
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    /** Distancia al id mas alto para obtener uno que seguro no existe. */
    private static final long MISSING_ID_OFFSET = 1_000_000L;

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper mapper;

    private MockMvc mvc;
    private String owner;
    private String stranger;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        owner = UUID.randomUUID().toString();
        stranger = UUID.randomUUID().toString();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este test. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE author_id = ?)", owner);
        jdbc.update("DELETE FROM teoricos.items WHERE author_id = ?", owner);
    }

    @Test
    @DisplayName("HU90-Escenario3 - El dueno lee la clave de correccion de su item")
    void hu90Scenario3TheOwnerReadsTheCriterion() throws Exception {
        final long itemId = ownersItem();

        mvc.perform(asProfessor(get(ITEMS_URL + itemId), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criterion.correct_value").value(true));
    }

    @Test
    @DisplayName("HU90-Escenario3 - Un item ajeno da el mismo 404 que un id inexistente y no revela la clave")
    void hu90Scenario3AForeignItemLooksExactlyLikeAMissingOne() throws Exception {
        CourseGuardStubs.strangerToEveryCourse(courseBankGuard, stranger);
        final long itemId = ownersItem();
        final long missingId = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM teoricos.items", Long.class)
                + MISSING_ID_OFFSET;

        final String foreign = mvc.perform(asProfessor(get(ITEMS_URL + itemId), stranger))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        final String missing = mvc.perform(asProfessor(get(ITEMS_URL + missingId), stranger))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(foreign).doesNotContain("correct_value");
        assertThat(comparable(foreign, itemId)).isEqualTo(comparable(missing, missingId));
    }

    private long ownersItem() {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, owner, Instant.now());
        item.setCourseCohortId(COURSE);
        item.addVersion("Java compila a bytecode", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
        return items.saveAndFlush(item).getId();
    }

    /**
     * El cuerpo del error sin lo que cambia en cada pedido: la hora y el id pedido, que el cliente ya conoce.
     *
     * @param body     el cuerpo del 404
     * @param itemId   el id que se pidio
     * @return el cuerpo listo para comparar
     */
    private JsonNode comparable(final String body, final long itemId) {
        final ObjectNode node = (ObjectNode) mapper.readTree(body.replace(String.valueOf(itemId), "{itemId}"));
        node.remove("timestamp");
        return node;
    }

    private static MockHttpServletRequestBuilder asProfessor(final MockHttpServletRequestBuilder builder,
                                                             final String userId) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, userId)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
