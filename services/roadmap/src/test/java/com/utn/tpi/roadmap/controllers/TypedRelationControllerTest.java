package com.utn.tpi.roadmap.controllers;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.support.TypedRelationFixtures.TwoUnits;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static com.utn.tpi.roadmap.support.TypedRelationFixtures.relationJson;
import static com.utn.tpi.roadmap.support.TypedRelationFixtures.twoUnits;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-65.5 (HU-65): contrato HTTP de {@code /roadmaps/{roadmapId}/relations} y
 * {@code /hidden-relation-types}. Prueba el JSON en snake_case, los códigos de
 * error del catálogo y quién puede editar, con la cadena de seguridad real.
 * Mismos dobles que {@code RoadmapRoutesTest}, así Spring reutiliza el contexto.
 */
@SpringBootTest
@DisplayName("TypedRelationController")
class TypedRelationControllerTest {

    private static final String API = "/api/roadmap/roadmaps/";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private CourseGroupsClient groups;

    @MockitoBean
    private CourseRestrictionsClient restrictions;

    @MockitoBean
    private CourseParticipantsClient participants;

    private final UUID professor = UUID.randomUUID();

    private MockMvc mvc;

    private TwoUnits roadmap;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        roadmap = twoUnits(graph, roadmaps, UUID.randomUUID());
        when(ownership.isOwner(professor, roadmap.courseCohortId())).thenReturn(true);
    }

    @Nested
    @DisplayName("POST /relations")
    class Create {

        @Test
        void answers201WithTheRelationInSnakeCase() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "related_to"), as(professor))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.id").isNotEmpty())
                    .andExpect(jsonPath("$.data.element").value("node"))
                    .andExpect(jsonPath("$.data.source_id").value(roadmap.variables().toString()))
                    .andExpect(jsonPath("$.data.target_id").value(roadmap.loops().toString()))
                    .andExpect(jsonPath("$.data.relation_type").value("related_to"))
                    .andExpect(jsonPath("$.data.affects_unlock").value(false))
                    .andExpect(jsonPath("$.data.visible").value(true));
        }

        @Test
        void keepsTheLabelAndVisibilitySentByTheFront() throws Exception {
            String body = "{\"source_id\":\"" + roadmap.firstSection() + "\",\"target_id\":\""
                    + roadmap.secondSection() + "\",\"relation_type\":\"part_of\",\"label\":\"Incluye\","
                    + "\"visible\":false}";

            createRelation(body, as(professor))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.element").value("section"))
                    .andExpect(jsonPath("$.data.label").value("Incluye"))
                    .andExpect(jsonPath("$.data.visible").value(false));
        }

        @Test
        void rejectsRequiresWithItsOwnCode() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "requires"), as(professor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_REQUIRES_USES_RULES"));
        }

        @Test
        void rejectsATypeOutsideTheCatalogWithTheValueInTheParams() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "causes"), as(professor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_TYPE_UNKNOWN"))
                    .andExpect(jsonPath("$.params.relationType").value("causes"));
        }

        @Test
        void rejectsPiecesOfDifferentLevels() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.secondSection(), "part_of"), as(professor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_ENDPOINTS_INVALID"));
        }

        @Test
        void rejectsADuplicateWith409() throws Exception {
            String body = relationJson(roadmap.variables(), roadmap.loops(), "belongs_to");
            createRelation(body, as(professor)).andExpect(status().isCreated());

            createRelation(body, as(professor))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_DUPLICATE"));
        }

        @Test
        void rejectsCamelCaseKeysAsMissingFields() throws Exception {
            String body = "{\"sourceId\":\"" + roadmap.variables() + "\",\"targetId\":\"" + roadmap.loops()
                    + "\",\"relationType\":\"related_to\"}";

            createRelation(body, as(professor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void rejectsALabelLongerThanTheColumn() throws Exception {
            String body = "{\"source_id\":\"" + roadmap.variables() + "\",\"target_id\":\"" + roadmap.loops()
                    + "\",\"relation_type\":\"related_to\",\"label\":\"" + "x".repeat(81) + "\"}";

            createRelation(body, as(professor))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void letsAnAdminEditACourseThatIsNotTheirs() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "recommends"),
                    asRole(UUID.randomUUID(), Roles.ADMIN))
                    .andExpect(status().isCreated());
        }

        @Test
        void forbidsAProfessorWhoDoesNotOwnTheCourse() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "recommends"), as(UUID.randomUUID()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"));
        }

        @Test
        void forbidsAStudent() throws Exception {
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "recommends"),
                    asRole(UUID.randomUUID(), Roles.STUDENT))
                    .andExpect(status().isForbidden());
        }

        @Test
        void answers404ForAnUnknownRoadmap() throws Exception {
            mvc.perform(post(API + UUID.randomUUID() + "/relations").with(as(professor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(relationJson(roadmap.variables(), roadmap.loops(), "recommends")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND_BY_ID"));
        }
    }

    @Nested
    @DisplayName("PATCH /relations/{relationId}")
    class Update {

        @Test
        void changesTheTypeTheLabelAndTheVisibility() throws Exception {
            String id = relationId(relationJson(roadmap.variables(), roadmap.loops(), "related_to"));

            mvc.perform(updateRelation(id, "{\"relation_type\":\"belongs_to\",\"label\":\"Incluye\","
                            + "\"visible\":false}").with(as(professor)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.id").value(id))
                    .andExpect(jsonPath("$.data.relation_type").value("belongs_to"))
                    .andExpect(jsonPath("$.data.label").value("Incluye"))
                    .andExpect(jsonPath("$.data.visible").value(false))
                    .andExpect(jsonPath("$.data.affects_unlock").value(false));
        }

        @Test
        void keepsTheFieldsTheBodyDoesNotSend() throws Exception {
            String id = relationId("{\"source_id\":\"" + roadmap.variables() + "\",\"target_id\":\""
                    + roadmap.loops() + "\",\"relation_type\":\"part_of\",\"label\":\"Contiene\"}");

            mvc.perform(updateRelation(id, "{\"visible\":false}").with(as(professor)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.relation_type").value("part_of"))
                    .andExpect(jsonPath("$.data.label").value("Contiene"))
                    .andExpect(jsonPath("$.data.visible").value(false));
        }

        @Test
        void rejectsRequiresWithItsOwnCode() throws Exception {
            String id = relationId(relationJson(roadmap.variables(), roadmap.loops(), "recommends"));

            mvc.perform(updateRelation(id, "{\"relation_type\":\"requires\"}").with(as(professor)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_REQUIRES_USES_RULES"));
        }

        @Test
        void rejectsATypeOutsideTheCatalog() throws Exception {
            String id = relationId(relationJson(roadmap.variables(), roadmap.loops(), "recommends"));

            mvc.perform(updateRelation(id, "{\"relation_type\":\"causes\"}").with(as(professor)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_TYPE_UNKNOWN"))
                    .andExpect(jsonPath("$.params.relationType").value("causes"));
        }

        @Test
        void answers404ForAnUnknownRelation() throws Exception {
            mvc.perform(updateRelation(UUID.randomUUID().toString(), "{\"visible\":false}").with(as(professor)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_NOT_FOUND"));
        }

        @Test
        void rejectsChangingToATypeThatAlreadyUnitesTheSamePair() throws Exception {
            String id = relationId(relationJson(roadmap.variables(), roadmap.loops(), "related_to"));
            relationId(relationJson(roadmap.variables(), roadmap.loops(), "recommends"));

            mvc.perform(updateRelation(id, "{\"relation_type\":\"recommends\"}").with(as(professor)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_DUPLICATE"));
        }

        @Test
        void forbidsAProfessorWhoDoesNotOwnTheCourse() throws Exception {
            String id = relationId(relationJson(roadmap.variables(), roadmap.loops(), "related_to"));

            mvc.perform(updateRelation(id, "{\"visible\":false}").with(as(UUID.randomUUID())))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"));
        }
    }

    @Nested
    @DisplayName("GET y DELETE /relations")
    class ListAndDelete {

        @Test
        void listsTheRequiresAndTheInformativeRelations() throws Exception {
            graph.addPrerequisite(roadmap.loops(), roadmap.variables());
            createRelation(relationJson(roadmap.variables(), roadmap.loops(), "related_to"), as(professor))
                    .andExpect(status().isCreated());

            mvc.perform(get(API + roadmap.roadmapId() + "/relations").with(as(professor)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(2))
                    .andExpect(jsonPath("$.data[0].relation_type").value("requires"))
                    .andExpect(jsonPath("$.data[0].affects_unlock").value(true))
                    .andExpect(jsonPath("$.data[1].relation_type").value("related_to"));
        }

        @Test
        void deletesWith204AndTheRelationLeavesTheList() throws Exception {
            String created = createRelation(relationJson(roadmap.variables(), roadmap.loops(), "part_of"),
                    as(professor)).andReturn().getResponse().getContentAsString();
            String id = JsonPath.read(created, "$.data.id");

            mvc.perform(delete(API + roadmap.roadmapId() + "/relations/" + id).with(as(professor)))
                    .andExpect(status().isNoContent());

            mvc.perform(get(API + roadmap.roadmapId() + "/relations").with(as(professor)))
                    .andExpect(jsonPath("$.data.length()").value(0));
        }

        @Test
        void answers404WhenDeletingAnUnknownRelation() throws Exception {
            mvc.perform(delete(API + roadmap.roadmapId() + "/relations/" + UUID.randomUUID()).with(as(professor)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_NOT_FOUND"));
        }

        @Test
        void forbidsListingToAProfessorWhoDoesNotOwnTheCourse() throws Exception {
            mvc.perform(get(API + roadmap.roadmapId() + "/relations").with(as(UUID.randomUUID())))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("/hidden-relation-types")
    class HiddenTypes {

        @Test
        void savesAndReadsTheHiddenTypes() throws Exception {
            mvc.perform(put(API + roadmap.roadmapId() + "/hidden-relation-types").with(as(professor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"hidden_types\":[\"related_to\",\"belongs_to\"]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.roadmap_id").value(roadmap.roadmapId().toString()))
                    .andExpect(jsonPath("$.data.hidden_types[0]").value("belongs_to"))
                    .andExpect(jsonPath("$.data.hidden_types[1]").value("related_to"));

            mvc.perform(get(API + roadmap.roadmapId() + "/graph").with(as(professor)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.layout.hidden_types.length()").value(2));
        }

        @Test
        void rejectsABodyWithoutTheList() throws Exception {
            mvc.perform(put(API + roadmap.roadmapId() + "/hidden-relation-types").with(as(professor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void rejectsATypeOutsideTheCatalog() throws Exception {
            mvc.perform(put(API + roadmap.roadmapId() + "/hidden-relation-types").with(as(professor))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"hidden_types\":[\"is_a\"]}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_RELATION_TYPE_UNKNOWN"));
        }

        @Test
        void forbidsAStudent() throws Exception {
            mvc.perform(put(API + roadmap.roadmapId() + "/hidden-relation-types")
                            .with(asRole(UUID.randomUUID(), Roles.STUDENT))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"hidden_types\":[]}"))
                    .andExpect(status().isForbidden());
        }
    }

    private ResultActions createRelation(String body, RequestPostProcessor who) throws Exception {
        return mvc.perform(post(API + roadmap.roadmapId() + "/relations").with(who)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String relationId(String body) throws Exception {
        String created = createRelation(body, as(professor)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.data.id");
    }

    private MockHttpServletRequestBuilder updateRelation(String relationId, String body) {
        return patch(API + roadmap.roadmapId() + "/relations/" + relationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static RequestPostProcessor as(UUID professorId) {
        return asRole(professorId, Roles.COURSE_PROFESSOR);
    }

    private static RequestPostProcessor asRole(UUID userId, String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
