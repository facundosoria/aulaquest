package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.services.SubsectionGuard;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6, fase 1): subsecciones como zonas dentro de una unidad.
 * Contra H2 con las migraciones reales y los endpoints del editor: alta con
 * {@code parent_section_id}, respuesta anidada, posiciones relativas a las
 * hermanas y las validaciones del padre (vivo, del mismo roadmap, raíz, fijo
 * después del alta) y de la baja de un padre con zonas.
 */
@SpringBootTest
@DisplayName("Subsecciones del roadmap")
class SubsectionsTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SectionRepository sections;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Nested
    @DisplayName("alta y respuesta anidada")
    class Creation {

        @Test
        void createsASubsectionThatPointsToItsParent() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);

            mvc.perform(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Zona A", 1, unit)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.name").value("Zona A"))
                    .andExpect(jsonPath("$.data.sort_order").value(1))
                    .andExpect(jsonPath("$.data.parent_section_id").value(unit))
                    .andExpect(jsonPath("$.data.subsections").isEmpty());

            SectionEntity saved = sections.findByRoadmapOrderBySortOrderAsc(
                    sections.findById(UUID.fromString(unit)).orElseThrow().getRoadmap()).stream()
                    .filter(SectionEntity::isSubsection)
                    .findFirst()
                    .orElseThrow();
            assertThat(saved.parentSectionId()).isEqualTo(UUID.fromString(unit));
        }

        @Test
        void aUnitCreatedWithoutParentIsARoot() throws Exception {
            mvc.perform(json(post(API + "/courses/" + course + "/sections"), "{\"name\":\"Raíz\",\"sort_order\":1}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.data.parent_section_id").doesNotExist())
                    .andExpect(jsonPath("$.data.subsections").isEmpty());
        }

        @Test
        void theRoadmapOnlyListsTheRootsAndNestsEachSubsectionInItsParent() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zoneA = newSubsection("Zona A", 1, first);
            String zoneB = newSubsection("Zona B", 2, first);
            String zoneC = newSubsection("Zona C", 1, second);

            roadmap()
                    .andExpect(jsonPath("$.data.sections", hasSize(2)))
                    .andExpect(jsonPath("$.data.sections[0].id").value(first))
                    .andExpect(jsonPath("$.data.sections[1].id").value(second))
                    .andExpect(jsonPath("$.data.sections[0].subsections[0].id").value(zoneA))
                    .andExpect(jsonPath("$.data.sections[0].subsections[1].id").value(zoneB))
                    .andExpect(jsonPath("$.data.sections[0].subsections[0].parent_section_id").value(first))
                    .andExpect(jsonPath("$.data.sections[1].subsections[0].id").value(zoneC))
                    .andExpect(jsonPath("$.data.sections[1].subsections", hasSize(1)));
        }

        @Test
        void aNodeCreatedInASubsectionTravelsInsideTheZone() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);
            String node = createNode(zone);

            roadmap()
                    .andExpect(jsonPath("$.data.sections[0].nodes", hasSize(2)))
                    .andExpect(jsonPath("$.data.sections[0].subsections[0].nodes[0].id").value(node));
        }

        @Test
        void theEditOfAParentAnswersWithItsSubsections() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);

            mvc.perform(json(put(API + "/sections/" + unit), "{\"name\":\"Unidad renombrada\",\"sort_order\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("Unidad renombrada"))
                    .andExpect(jsonPath("$.data.subsections[0].id").value(zone));
        }
    }

    @Nested
    @DisplayName("posiciones relativas a las hermanas")
    class Positions {

        @Test
        void aSubsectionAtPositionOneDoesNotPushTheRoots() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);

            newSubsection("Zona A", 1, first);

            assertThat(sortOrderOf(first)).isEqualTo(1);
            assertThat(sortOrderOf(second)).isEqualTo(2);
        }

        @Test
        void aRootAtPositionOneDoesNotPushTheSubsections() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, first);

            newSection(course, "Unidad nueva", 1);

            assertThat(sortOrderOf(zone)).isEqualTo(1);
            assertThat(sortOrderOf(first)).isEqualTo(2);
        }

        @Test
        void aNewSubsectionPushesOnlyItsSisters() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zoneA = newSubsection("Zona A", 1, first);
            String zoneOfSecond = newSubsection("Zona C", 1, second);

            String zoneB = newSubsection("Zona B", 1, first);

            assertThat(sortOrderOf(zoneB)).isEqualTo(1);
            assertThat(sortOrderOf(zoneA)).isEqualTo(2);
            assertThat(sortOrderOf(zoneOfSecond)).isEqualTo(1);
        }

        @Test
        void movingASubsectionOnlyReordersItsSisters() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zoneA = newSubsection("Zona A", 1, first);
            String zoneB = newSubsection("Zona B", 2, first);
            String zoneC = newSubsection("Zona C", 3, first);

            mvc.perform(json(patch(API + "/sections/" + zoneC), "{\"sort_order\":1}"))
                    .andExpect(status().isOk());

            assertThat(sortOrderOf(zoneC)).isEqualTo(1);
            assertThat(sortOrderOf(zoneA)).isEqualTo(2);
            assertThat(sortOrderOf(zoneB)).isEqualTo(3);
            assertThat(sortOrderOf(first)).isEqualTo(1);
            assertThat(sortOrderOf(second)).isEqualTo(2);
            roadmap().andExpect(jsonPath("$.data.sections[0].subsections[0].id").value(zoneC));
        }

        @Test
        void movingARootDoesNotTouchTheSubsections() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zone = newSubsection("Zona A", 1, second);

            mvc.perform(json(patch(API + "/sections/" + second), "{\"sort_order\":1}"))
                    .andExpect(status().isOk());

            assertThat(sortOrderOf(second)).isEqualTo(1);
            assertThat(sortOrderOf(first)).isEqualTo(2);
            assertThat(sortOrderOf(zone)).isEqualTo(1);
        }
    }

    @Nested
    @DisplayName("validaciones del padre")
    class ParentValidation {

        @Test
        void rejectsAParentThatDoesNotExist() throws Exception {
            String unknown = UUID.randomUUID().toString();

            expectError(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Zona", 1, unknown)),
                    400, "ROADMAP_SECTION_PARENT_INVALID")
                    .andExpect(jsonPath("$.params.parentSectionId").value(unknown));
        }

        @Test
        void rejectsAParentFromAnotherRoadmap() throws Exception {
            String foreign = newSection(UUID.randomUUID(), "Unidad ajena", 1);
            newSection(course, "Unidad 1", 1);

            expectError(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Zona", 1, foreign)),
                    400, "ROADMAP_SECTION_PARENT_INVALID");
            roadmap()
                    .andExpect(jsonPath("$.data.sections", hasSize(1)))
                    .andExpect(jsonPath("$.data.sections[0].subsections").isEmpty());
        }

        @Test
        void rejectsAParentThatWasRemoved() throws Exception {
            String removed = newSection(course, "Unidad dada de baja", 1);
            mvc.perform(delete(API + "/sections/" + removed).with(professor())).andExpect(status().isNoContent());

            expectError(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Zona", 1, removed)),
                    400, "ROADMAP_SECTION_PARENT_INVALID");
        }

        @Test
        void acceptsZonesInsideZonesUpToTheMaximumDepth() throws Exception {
            String parent = newSection(course, "Unidad 1", 1);
            for (int level = 1; level <= SubsectionGuard.MAX_DEPTH; level++) {
                parent = newSubsection("Zona nivel " + level, 1, parent);
            }

            expectError(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Una más", 1, parent)),
                    400, "ROADMAP_SECTION_TOO_DEEP")
                    .andExpect(jsonPath("$.params.parentSectionId").value(parent))
                    .andExpect(jsonPath("$.params.maxDepth").value(SubsectionGuard.MAX_DEPTH));
        }

        @Test
        void theNameStaysUniqueAcrossRootsAndSubsections() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);

            expectError(json(post(API + "/courses/" + course + "/sections"), subsectionBody("Unidad 1", 1, unit)),
                    409, "ROADMAP_SECTION_DUPLICATE_NAME");
        }
    }

    @Nested
    @DisplayName("el padre no cambia después del alta (S7)")
    class ParentIsFixed {

        @Test
        void anEditWithAnotherParentIsRejectedAndChangesNothing() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);
            String zone = newSubsection("Zona A", 1, first);

            expectError(json(put(API + "/sections/" + zone), subsectionBody("Zona movida", 1, second)),
                    400, "ROADMAP_SECTION_PARENT_IMMUTABLE");

            SectionEntity kept = sections.findById(UUID.fromString(zone)).orElseThrow();
            assertThat(kept.parentSectionId()).isEqualTo(UUID.fromString(first));
            assertThat(kept.getName()).isEqualTo("Zona A");
        }

        @Test
        void aRootCannotBeTurnedIntoASubsection() throws Exception {
            String first = newSection(course, "Unidad 1", 1);
            String second = newSection(course, "Unidad 2", 2);

            expectError(json(put(API + "/sections/" + second), subsectionBody("Unidad 2", 2, first)),
                    400, "ROADMAP_SECTION_PARENT_IMMUTABLE");

            assertThat(sections.findById(UUID.fromString(second)).orElseThrow().isSubsection()).isFalse();
        }

        @Test
        void anEditWithTheSameParentIsAccepted() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);

            mvc.perform(json(put(API + "/sections/" + zone), subsectionBody("Zona renombrada", 1, unit)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("Zona renombrada"))
                    .andExpect(jsonPath("$.data.parent_section_id").value(unit));
        }

        @Test
        void anEditWithoutParentKeepsTheOneItHas() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);

            mvc.perform(json(put(API + "/sections/" + zone), "{\"name\":\"Zona renombrada\",\"sort_order\":1}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.parent_section_id").value(unit));

            assertThat(sections.findById(UUID.fromString(zone)).orElseThrow().parentSectionId())
                    .isEqualTo(UUID.fromString(unit));
        }
    }

    @Nested
    @DisplayName("baja (S5)")
    class Removal {

        @Test
        void aParentWithLiveSubsectionsCannotBeRemoved() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            newSubsection("Zona A", 1, unit);
            newSubsection("Zona B", 2, unit);

            expectError(delete(API + "/sections/" + unit).with(professor()), 409, "ROADMAP_SECTION_HAS_SUBSECTIONS")
                    .andExpect(jsonPath("$.params.sectionId").value(unit))
                    .andExpect(jsonPath("$.params.subsections").value(2));

            assertThat(sections.findById(UUID.fromString(unit))).isPresent();
        }

        @Test
        void aSubsectionCanBeRemovedAndLeavesItsParent() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zoneA = newSubsection("Zona A", 1, unit);
            String zoneB = newSubsection("Zona B", 2, unit);

            mvc.perform(delete(API + "/sections/" + zoneA).with(professor())).andExpect(status().isNoContent());

            roadmap()
                    .andExpect(jsonPath("$.data.sections", hasSize(1)))
                    .andExpect(jsonPath("$.data.sections[0].subsections", hasSize(1)))
                    .andExpect(jsonPath("$.data.sections[0].subsections[0].id").value(zoneB));
        }

        @Test
        void onceItsSubsectionsAreGoneTheParentCanBeRemoved() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);
            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            mvc.perform(delete(API + "/sections/" + unit).with(professor())).andExpect(status().isNoContent());

            assertThat(sections.findById(UUID.fromString(unit))).isEmpty();
        }
    }

    @Nested
    @DisplayName("vista de grafo")
    class GraphView {

        // El roadmap anida las zonas; la vista de grafo las tiene que dibujar
        // igual como grupos, con sus nodos y las aristas que las tocan.

        @Test
        void theGraphDrawsTheZoneAsAGroupWithItsNode() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String unitNode = createNode(unit);
            String zone = newSubsection("Zona A", 1, unit);
            String zoneNode = createNode(zone);

            graph()
                    .andExpect(jsonPath("$.data.layout.sections", hasSize(2)))
                    .andExpect(jsonPath("$.data.layout.sections[0].id").value(unit))
                    .andExpect(jsonPath("$.data.layout.sections[0].parent_section_id").doesNotExist())
                    .andExpect(jsonPath("$.data.layout.sections[1].id").value(zone))
                    .andExpect(jsonPath("$.data.layout.sections[1].parent_section_id").value(unit))
                    .andExpect(jsonPath("$.data.nodes", hasSize(4)))
                    .andExpect(jsonPath("$.data.nodes[?(@.id == '" + unitNode + "')].section_id").value(unit))
                    .andExpect(jsonPath("$.data.nodes[?(@.id == '" + zoneNode + "')].section_id").value(zone));
        }

        @Test
        void theGraphKeepsTheEdgeBetweenAUnitNodeAndAZoneNode() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String unitNode = createNode(unit);
            String zone = newSubsection("Zona A", 1, unit);
            String zoneNode = createNode(zone);
            mvc.perform(json(post(API + "/nodes/" + zoneNode + "/prerequisites"),
                            "{\"prerequisite_node_id\":\"" + unitNode + "\"}"))
                    .andExpect(status().isCreated());

            graph()
                    .andExpect(jsonPath("$.data.edges", hasSize(1)))
                    .andExpect(jsonPath("$.data.edges[0].relation_type").value("requires"))
                    .andExpect(jsonPath("$.data.edges[0].source_id").value(unitNode))
                    .andExpect(jsonPath("$.data.edges[0].target_id").value(zoneNode));
        }

        @Test
        void aRemovedZoneLeavesTheGraphWithItsNodes() throws Exception {
            String unit = newSection(course, "Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, unit);
            createNode(zone);
            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            graph()
                    .andExpect(jsonPath("$.data.layout.sections", hasSize(1)))
                    .andExpect(jsonPath("$.data.nodes", hasSize(2)));
        }

        private ResultActions graph() throws Exception {
            return mvc.perform(get(API + "/courses/" + course + "/graph").with(professor()))
                    .andExpect(status().isOk());
        }
    }

    private ResultActions roadmap() throws Exception {
        return mvc.perform(get(API + "/courses/" + course).with(professor())).andExpect(status().isOk());
    }

    private ResultActions expectError(MockHttpServletRequestBuilder request, int status, String code)
            throws Exception {
        return mvc.perform(request)
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private int sortOrderOf(String sectionId) {
        return sections.findById(UUID.fromString(sectionId)).orElseThrow().getSortOrder();
    }

    private String newSection(UUID courseId, String name, int order) throws Exception {
        return create(API + "/courses/" + courseId + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections", subsectionBody(name, order, parentId));
    }

    private static String subsectionBody(String name, int order, String parentId) {
        return "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}";
    }

    private String createNode(String sectionId) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"mandatory\":true,\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String body) throws Exception {
        String response = mvc.perform(json(post(url), body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
