package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.BadgeAwardEntity;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-20, T-20.2: catálogo de insignias bajo {@code /courses/{courseId}/badges}.
 */
@SpringBootTest
class BadgeCatalogTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private GraphService graphService;

    @Autowired
    private BadgeAwardRepository awards;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID owner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(owner, course)).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
    }

    /** Escenario 1 (CA1, CA2): el dueño crea una MIN_XP 500 y la ve junto a las del sistema. */
    @Test
    void ownerCreatesBadgeAndSeesItWithSystemOnes() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Constante", "MIN_XP", 500, "GENERIC_STAR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.origin").value("TEACHER"))
                .andExpect(jsonPath("$.data.criterion_value").value(500));

        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> origins = JsonPath.read(list, "$.data[*].origin");
        assertTrue(origins.contains("TEACHER"));
        assertTrue(origins.contains("SYSTEM"));
    }

    /** Escenario 2 (CA3): un criterio inexistente se rechaza con 400. */
    @Test
    void unknownCriterionIsRejected() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Rara", "NO_EXISTE", 1, "GENERIC_STAR")))
                .andExpect(status().isBadRequest());
    }

    /** Escenario 3: otro profesor recibe 403 y no crea nada. */
    @Test
    void otherProfessorIsForbidden() throws Exception {
        UUID stranger = UUID.randomUUID();
        when(ownership.isOwner(stranger, course)).thenReturn(false);

        mvc.perform(post(url()).with(actingAs(stranger)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ajena", "MIN_XP", 500, "GENERIC_STAR")))
                .andExpect(status().isForbidden());
        assertEquals(0, badges.findByCourseCohortIdIsNullOrCourseCohortId(course).stream()
                .filter(b -> "Ajena".equals(b.getName())).count());
    }

    /** Un alumno no entra al catálogo. */
    @Test
    void studentIsForbidden() throws Exception {
        mvc.perform(get(url()).with(actingAs(Roles.STUDENT, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /** Un GESTOR ve el catálogo de una cohorte ajena, sin consultar el dueño en Courses. */
    @Test
    void gestorSeesTheCatalogOfAForeignCohort() throws Exception {
        mvc.perform(get(url()).with(actingAs(Roles.GESTOR, UUID.randomUUID())))
                .andExpect(status().isOk());
        verify(ownership, never()).isOwner(any(), any());
    }

    /** Un GESTOR crea, edita y da de baja en una cohorte ajena, como ADMIN. */
    @Test
    void gestorManagesTheCatalogOfAForeignCohort() throws Exception {
        UUID gestor = UUID.randomUUID();
        String created = mvc.perform(post(url()).with(actingAs(Roles.GESTOR, gestor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Del gestor", "MIN_XP", 100, "GENERIC_STAR")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(put(url() + "/" + id).with(actingAs(Roles.GESTOR, gestor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Del gestor", "MIN_XP", 900, "GENERIC_STAR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.criterion_value").value(900));

        mvc.perform(delete(url() + "/" + id).with(actingAs(Roles.GESTOR, gestor)))
                .andExpect(status().isNoContent());
        verify(ownership, never()).isOwner(any(), any());
    }

    /** Un profesor ajeno sigue sin poder listar el catálogo. */
    @Test
    void foreignProfessorCannotListTheCatalog() throws Exception {
        mvc.perform(get(url()).with(actingAs(Roles.COURSE_PROFESSOR, UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    /** Valor faltante, ícono ajeno al catálogo y nodo faltante responden 400. */
    @Test
    void invalidFieldsAreRejected() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("SinValor", "MIN_XP", null, "GENERIC_STAR")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("IconoMalo", "ZONE_P90", null, "dragon_rosa")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"SinNodo\",\"type\":\"PER_NODE\",\"criterion\":\"NODE_NO_RETRIES\","
                                + "\"icon_code\":\"GENERIC_STAR\"}"))
                .andExpect(status().isBadRequest());
    }

    /** Las insignias del profesor aceptan todo el arte de insignias, además de los genéricos. */
    @Test
    void artIconsAreAcceptedForBadges() throws Exception {
        String[] art = {"badge_milestone_xp_bronze", "badge_milestone_xp_silver", "badge_milestone_xp_gold",
                "badge_level_up", "badge_streak_flame", "badge_first_steps", "badge_explorer", "badge_marathon",
                "badge_pioneer", "badge_perfect_section", "badge_first_try", "badge_second_chance",
                "badge_elite_zone", "badge_boss", "badge_event"};
        int xp = 100;
        for (String icon : art) {
            // Un XP distinto por insignia: dos con la misma regla serían un 409.
            mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                            .content(body("Arte " + icon, "MIN_XP", xp++, icon)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.icon_code").value(icon));
        }
    }

    /** Un criterio que ya traen las insignias fijas no se puede crear: repetiría la del sistema. */
    @Test
    void criteriaOfTheFixedBadgesCannotBeCreated() throws Exception {
        for (String criterion : new String[]{"SECTION_NO_LIVES_LOST", "NODE_NO_RETRIES", "LIFE_RECOVERED",
                "OPTIONAL_NODE_COMPLETED", "SECTION_IN_ONE_DAY", "FIRST_ON_NODE"}) {
            mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                            .content(body("Repetida " + criterion, criterion, null, "GENERIC_STAR")))
                    .andExpect(status().isBadRequest());
        }
    }

    /** Un valor sin sentido (XP, racha, porcentaje o nivel fuera de rango) responde 400. */
    @Test
    void valuesOutOfRangeAreRejected() throws Exception {
        String[][] bad = {{"MIN_XP", "1000001"}, {"MAX_STREAK", "366"}, {"ZONE_P90", "51"},
                {"LEVEL_REACHED", "201"}, {"MIN_XP", "0"}};
        for (String[] b : bad) {
            mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                            .content(body("Fuera " + b[0] + b[1], b[0], Integer.valueOf(b[1]), "GENERIC_STAR")))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("En rango", "MIN_XP", 1_000_000, "GENERIC_STAR")))
                .andExpect(status().isCreated());
    }

    /** Dos insignias con la misma regla darían dos premios por lo mismo: 409, también al editar. */
    @Test
    void repeatedRuleIsConflictButAnEditKeepsItsOwn() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Quinientos", "MIN_XP", 500, "GENERIC_STAR")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Otro nombre", "MIN_XP", 500, "GENERIC_GEM")))
                .andExpect(status().isConflict());
        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Quinientos editada", "MIN_XP", 500, "GENERIC_GEM")))
                .andExpect(status().isOk());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Seiscientos", "MIN_XP", 600, "GENERIC_STAR")))
                .andExpect(status().isCreated());
    }

    /**
     * Antes el back dejaba dos insignias con la misma regla: la vieja se puede seguir editando (nombre, texto, ícono)
     * mientras su regla no cambie, pero llevarla a una regla que otra ya tiene sigue siendo 409.
     */
    @Test
    void anOldBadgeThatRepeatsAnotherCanStillBeEditedUntilItsRuleChanges() throws Exception {
        badges.saveAndFlush(oldBadge("Vieja A", 700));
        UUID second = badges.saveAndFlush(oldBadge("Vieja B", 700)).getId();
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Mil", "MIN_XP", 1000, "GENERIC_STAR")))
                .andExpect(status().isCreated());

        mvc.perform(put(url() + "/" + second).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Vieja B editada", "MIN_XP", 700, "GENERIC_GEM")))
                .andExpect(status().isOk());
        mvc.perform(put(url() + "/" + second).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Vieja B editada", "MIN_XP", 1000, "GENERIC_GEM")))
                .andExpect(status().isConflict());
    }

    /** Los criterios del sistema no se ofrecen al profesor: 400 al crear y también al editar. */
    @Test
    void systemCriteriaAreRefusedOnCreateAndOnEdit() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Primero", "FIRST_ON_NODE", null, "GENERIC_STAR")))
                .andExpect(status().isBadRequest());
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Con XP", "MIN_XP", 300, "GENERIC_STAR")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Con XP", "FIRST_ON_NODE", null, "GENERIC_STAR")))
                .andExpect(status().isBadRequest());
    }

    /** Una insignia vieja que ya usa un criterio del sistema se sigue editando mientras no lo cambie. */
    @Test
    void anOldBadgeWithASystemCriterionCanBeEditedUnchanged() throws Exception {
        BadgeEntity old = oldBadge("Vieja de sistema", 1);
        old.setCriterion(BadgeCriterion.FIRST_ON_NODE);
        old.setCriterionValue(null);
        UUID id = badges.saveAndFlush(old).getId();

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Vieja de sistema editada", "FIRST_ON_NODE", null, "GENERIC_GEM")))
                .andExpect(status().isOk());
    }

    /** «Zona de élite» pide un porcentaje: sin valor es 400, con valor se crea. */
    @Test
    void eliteZoneNeedsItsTopPercent() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Élite sin valor", "ZONE_P90", null, "badge_elite_zone")))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Top cinco", "ZONE_P90", 5, "badge_elite_zone")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.criterion_value").value(5));
    }

    /** Una clave que no está en el catálogo de insignias sigue respondiendo 400 {@code badge.icon-invalid}. */
    @Test
    void unknownIconStillFailsWithIconInvalid() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("ArteFalso", "MIN_XP", 100, "badge_dragon")))
                .andExpect(status().isBadRequest());
    }

    /** El nombre es único en el curso (sin distinguir mayúsculas), también frente a las del sistema. */
    @Test
    void duplicateNameIsConflict() throws Exception {
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Única", "MIN_XP", 100, "GENERIC_GEM")))
                .andExpect(status().isCreated());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("única", "MIN_XP", 200, "GENERIC_GEM")))
                .andExpect(status().isConflict());
        mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Primeros pasos", "MIN_XP", 300, "GENERIC_GEM")))
                .andExpect(status().isConflict());
    }

    /** El profesor edita la suya; la del sistema es fija (403) y una ajena al curso no existe (404). */
    @Test
    void editsOwnBadgeButNotSystemOnes() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Editable", "MIN_XP", 100, "GENERIC_BOOK")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Editable", "MIN_XP", 900, "GENERIC_BOOK")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.criterion_value").value(900));

        mvc.perform(put(url() + "/b0d6e000-0000-4000-8000-000000000005").with(actingAs(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Hito", "MIN_XP", 900, "GENERIC_BOOK")))
                .andExpect(status().isForbidden());
        mvc.perform(put(url() + "/" + UUID.randomUUID()).with(actingAs(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Nada", "MIN_XP", 900, "GENERIC_BOOK")))
                .andExpect(status().isNotFound());
    }

    /** Quien ya ganó una insignia conserva su regla: si el profesor cambia la regla, es una insignia nueva. */
    @Test
    void changingTheRuleOfAnAwardedBadgeCreatesANewPendingOne() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ganada", "MIN_XP", 100, "GENERIC_BOOK")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");
        awards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(course).studentId(UUID.randomUUID())
                .badgeId(UUID.fromString(id)).awardedAt(Instant.now()).build());

        String edited = mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Ganada", "MIN_XP", 900, "GENERIC_BOOK")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.criterion_value").value(900)).andReturn().getResponse().getContentAsString();

        assertFalse(id.equals(JsonPath.read(edited, "$.data.id")));
        assertTrue(awards.existsByBadgeId(UUID.fromString(id)));
        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(list, "$.data[*].id");
        assertFalse(ids.contains(id));
        assertTrue(ids.contains(JsonPath.<String>read(edited, "$.data.id")));
    }

    /** Con otro nodo la regla es otra: editar en el lugar conservaría created_at y sería retroactiva. */
    @Test
    void pointingAnUnawardedBadgeToAnotherNodeCreatesANewOne() throws Exception {
        BadgeEntity perNode = oldBadge("Por nodo", 1);
        perNode.setType(BadgeType.PER_NODE);
        perNode.setCriterion(BadgeCriterion.SPECIFIC_MANDATORY_NODE);
        perNode.setCriterionValue(null);
        UUID section = graphService.createSection(course, new SectionRequest("Unidad", 1)).id();
        perNode.setNodeId(contentNode(section, "Lectura 1", 1));
        UUID id = badges.saveAndFlush(perNode).getId();
        UUID other = contentNode(section, "Lectura 2", 2);

        String edited = mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Por nodo\",\"type\":\"PER_NODE\",\"criterion\":"
                                + "\"SPECIFIC_MANDATORY_NODE\",\"node_id\":\"" + other
                                + "\",\"icon_code\":\"GENERIC_STAR\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertFalse(id.toString().equals(JsonPath.read(edited, "$.data.id")));
        assertTrue(badges.findById(id).isEmpty());
    }

    /** Sin nadie que la haya ganado, o con solo cambios de texto, se edita en el lugar. */
    @Test
    void editingTheNameOfAnAwardedBadgeKeepsIt() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Vieja", "MIN_XP", 100, "GENERIC_BOOK")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");
        awards.saveAndFlush(BadgeAwardEntity.builder().courseCohortId(course).studentId(UUID.randomUUID())
                .badgeId(UUID.fromString(id)).awardedAt(Instant.now()).build());

        mvc.perform(put(url() + "/" + id).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Renombrada", "MIN_XP", 100, "GENERIC_BOOK")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id));
    }

    /** Escenario (T-30.2, CA1): el dueño da de baja la suya y deja de estar en el catálogo. */
    @Test
    void ownerDeletesOwnBadgeAndItLeavesTheCatalog() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Temporal", "MIN_XP", 100, "GENERIC_GEM")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(delete(url() + "/" + id).with(actingAs(owner)))
                .andExpect(status().isNoContent());

        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(list, "$.data[*].id");
        assertFalse(ids.contains(id));
    }

    /** Ya dada de baja, un segundo DELETE no existe más para el profesor (404). */
    @Test
    void deletingAnAlreadyDeletedBadgeIsNotFound() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Dos veces", "MIN_XP", 100, "GENERIC_GEM")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        mvc.perform(delete(url() + "/" + id).with(actingAs(owner)))
                .andExpect(status().isNoContent());
        mvc.perform(delete(url() + "/" + id).with(actingAs(owner)))
                .andExpect(status().isNotFound());
    }

    /** La insignia del sistema no se da de baja (403) y sigue en el catálogo. */
    @Test
    void systemBadgeCannotBeDeleted() throws Exception {
        mvc.perform(delete(url() + "/b0d6e000-0000-4000-8000-000000000005").with(actingAs(owner)))
                .andExpect(status().isForbidden());

        String list = mvc.perform(get(url()).with(actingAs(owner)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> ids = JsonPath.read(list, "$.data[*].id");
        assertTrue(ids.contains("b0d6e000-0000-4000-8000-000000000005"));
    }

    /** Un profesor que no es dueño recibe 403 y la insignia sigue vigente. */
    @Test
    void strangerCannotDeleteABadge() throws Exception {
        String created = mvc.perform(post(url()).with(actingAs(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Protegida", "MIN_XP", 100, "GENERIC_GEM")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.data.id");

        UUID stranger = UUID.randomUUID();
        when(ownership.isOwner(stranger, course)).thenReturn(false);
        mvc.perform(delete(url() + "/" + id).with(actingAs(stranger)))
                .andExpect(status().isForbidden());
        assertTrue(badges.findByCourseCohortIdIsNullOrCourseCohortId(course).stream()
                .anyMatch(b -> id.equals(b.getId().toString())));
    }

    /** Una insignia inexistente no se da de baja (404). */
    @Test
    void deletingAnUnknownBadgeIsNotFound() throws Exception {
        mvc.perform(delete(url() + "/" + UUID.randomUUID()).with(actingAs(owner)))
                .andExpect(status().isNotFound());
    }

    private UUID contentNode(UUID section, String name, int order) {
        return graphService.createNode(section, new NodeRequest(NodeType.CONTENT, name, order, null, false,
                LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null)).id();
    }

    private String url() {
        return API + "/courses/" + course + "/badges";
    }

    /** Insignia del curso creada sin pasar por la validación de regla repetida, como las anteriores a ella. */
    private BadgeEntity oldBadge(String name, int xp) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(course);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName(name);
        badge.setCriterion(BadgeCriterion.MIN_XP);
        badge.setCriterionValue(xp);
        badge.setIconCode("GENERIC_STAR");
        return badge;
    }

    private static String body(String name, String criterion, Integer value, String icon) {
        return "{\"name\":\"" + name + "\",\"type\":\"CROSS_CUTTING\",\"criterion\":\"" + criterion + "\","
                + (value == null ? "" : "\"criterion_value\":" + value + ",")
                + "\"icon_code\":\"" + icon + "\"}";
    }

    private static RequestPostProcessor actingAs(UUID userId) {
        return actingAs(Roles.COURSE_PROFESSOR, userId);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }
}
