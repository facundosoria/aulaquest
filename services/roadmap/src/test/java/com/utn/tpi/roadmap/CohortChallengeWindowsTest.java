package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.common.security.RoadmapServiceScopes;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.CohortWindowFixtures.allDates;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /courses/{courseCohortId}/challenges/windows} (#452) sobre el stack HTTP real:
 * permisos del profesor dueño, filtro por rango y la misma ventana que el endpoint de a uno.
 */
@SpringBootTest
class CohortChallengeWindowsTest {

    private static final String API = "/api/roadmap";

    private static final String CHALLENGE_IDS = "$.data[*].challenge_id";

    private static final String OCT_10 = "2026-10-10T00:00:00Z";

    private static final String OCT_20 = "2026-10-20T00:00:00Z";

    private static final String OCT_31 = "2026-10-31T00:00:00Z";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motor;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID loops = UUID.randomUUID();

    private final UUID arrays = UUID.randomUUID();

    private SectionEntity unit;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        restrictions().reset();
        lenient().when(ownership.isOwner(professor, course)).thenReturn(true);
        lenient().when(motor.lookupChallenges(anyList())).thenAnswer(call -> {
            List<UUID> ids = call.getArgument(0);
            return ids.stream().map(id -> new MotorChallenge(id, NodeType.PRACTICAL_CHALLENGE,
                    id.equals(loops) ? "Bucles" : "Arreglos")).toList();
        });
        unit = unitOf(roadmap(true, false), null);
    }

    private InMemoryCourseRestrictionsClient restrictions() {
        return (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
    }

    private RoadmapEntity roadmap(boolean primary, boolean archived) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(course);
        roadmap.setName(primary ? "Principal" : "Alternativo");
        roadmap.setPrimary(primary);
        roadmap.setArchived(archived);
        return roadmaps.save(roadmap);
    }

    private SectionEntity unitOf(RoadmapEntity roadmap, UUID courseSectionId) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        section.setCourseSectionId(courseSectionId);
        return sections.save(section);
    }

    private UUID challengeNode(SectionEntity section, UUID challengeId, String from, String until) {
        return challengeNode(section, challengeId, from, until, true);
    }

    private UUID challengeNode(SectionEntity section, UUID challengeId, String from, String until, boolean available) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Desafío");
        node.setSortOrder(1);
        node.setChallengeId(challengeId);
        node.setAvailable(available);
        node.setAvailableFrom(from == null ? null : Instant.parse(from));
        node.setAvailableUntil(until == null ? null : Instant.parse(until));
        return nodes.save(node).getId();
    }

    private ResultActions windows(String query, String role, UUID userId) throws Exception {
        return mvc.perform(as(get(API + "/courses/" + course + "/challenges/windows" + query), role, userId));
    }

    private ResultActions ownerWindows(String query) throws Exception {
        return windows(query, Roles.COURSE_PROFESSOR, professor);
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String role, UUID userId) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", userId.toString())
                .header("X-User-Roles", role)
                .header("X-Organization-Id", TestOrganization.ID.toString());
    }

    @Nested
    @DisplayName("contenido")
    class Content {

        @Test
        @DisplayName("el profesor dueño recibe las ventanas en snake_case, ordenadas por cierre")
        void ownerGetsWindowsInSnakeCase() throws Exception {
            UUID loopsNode = challengeNode(unit, loops, OCT_10, OCT_31);
            challengeNode(unit, arrays, null, OCT_20);

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(arrays.toString(), loops.toString())))
                    .andExpect(jsonPath("$.data[1].node_id").value(loopsNode.toString()))
                    .andExpect(jsonPath("$.data[1].course_cohort_id").value(course.toString()))
                    .andExpect(jsonPath("$.data[1].title").value("Bucles"))
                    .andExpect(jsonPath("$.data[1].from").value(OCT_10))
                    .andExpect(jsonPath("$.data[1].until").value(OCT_31))
                    .andExpect(jsonPath("$.data[0].from").isEmpty());
        }

        @Test
        @DisplayName("excluye desafíos sin fechas, nodos no disponibles y roadmaps archivados")
        void excludesWhatTheCalendarCannotShow() throws Exception {
            challengeNode(unit, loops, OCT_10, OCT_20);
            challengeNode(unit, UUID.randomUUID(), null, null);
            challengeNode(unit, UUID.randomUUID(), OCT_10, OCT_20, false);
            challengeNode(unitOf(roadmap(false, true), null), UUID.randomUUID(), OCT_10, OCT_20);

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(loops.toString())));
        }

        @Test
        @DisplayName("excluye los nodos dados de baja")
        void excludesSoftDeletedNodes() throws Exception {
            challengeNode(unit, loops, OCT_10, OCT_20);
            NodeEntity deleted = nodes.findById(challengeNode(unit, UUID.randomUUID(), OCT_10, OCT_20)).orElseThrow();
            deleted.softDelete();
            nodes.save(deleted);

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(loops.toString())));
        }

        @Test
        @DisplayName("excluye los desafíos que el Motor dio de baja (challenge_unavailable)")
        void excludesUnavailableChallenges() throws Exception {
            challengeNode(unit, loops, OCT_10, OCT_20);
            NodeEntity withdrawn = nodes.findById(challengeNode(unit, UUID.randomUUID(), OCT_10, OCT_20))
                    .orElseThrow();
            withdrawn.setChallengeUnavailable(true);
            nodes.save(withdrawn);

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(loops.toString())));
        }

        @Test
        @DisplayName("un desafío en dos roadmaps de la cohorte sale una vez por nodo")
        void challengeInTwoRoadmaps_isListedPerNode() throws Exception {
            UUID primaryNode = challengeNode(unit, loops, OCT_10, OCT_20);
            UUID alternateNode = challengeNode(unitOf(roadmap(false, false), null), loops, OCT_10, OCT_31);

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[*].node_id",
                            containsInAnyOrder(primaryNode.toString(), alternateNode.toString())));
        }

        @Test
        @DisplayName("una cohorte sin desafíos devuelve una lista vacía")
        void emptyCohort_returnsEmptyList() throws Exception {
            ownerWindows("").andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        }
    }

    @Nested
    @DisplayName("rango del calendario")
    class Range {

        @Test
        @DisplayName("con from y to devuelve sólo las ventanas que se solapan con el mes")
        void fromAndTo_filterByOverlap() throws Exception {
            challengeNode(unit, loops, "2026-10-25T00:00:00Z", "2026-11-05T00:00:00Z");
            challengeNode(unit, arrays, "2026-11-10T00:00:00Z", "2026-11-20T00:00:00Z");

            ownerWindows("?from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z").andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(loops.toString())));
        }

        @Test
        @DisplayName("un rango invertido o vacío responde 400 con Problem Details")
        void invalidRange_isBadRequest() throws Exception {
            ownerWindows("?from=" + OCT_31 + "&to=" + OCT_10).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_CALENDAR_RANGE_INVALID"));
            ownerWindows("?from=" + OCT_10 + "&to=" + OCT_10).andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("una fecha que no es ISO-8601 responde 400")
        void malformedDate_isBadRequest() throws Exception {
            ownerWindows("?from=octubre").andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("paridad con /challenges/{challengeId}/window")
    class Parity {

        @Test
        @DisplayName("cada ventana coincide con la del endpoint de a uno para su nodo")
        void everyItemMatchesTheSingleWindow() throws Exception {
            UUID courseSection = UUID.randomUUID();
            restrictions().put(courseSection, allDates("2026-10-12T09:00:00", "2026-10-28T23:59:00"));
            SectionEntity anchored = unitOf(roadmap(false, false), courseSection);
            challengeNode(anchored, loops, OCT_10, OCT_31);
            challengeNode(unit, arrays, OCT_10, OCT_20);

            String body = ownerWindows("").andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            List<String> nodeIds = JsonPath.read(body, "$.data[*].node_id");
            assertThat(nodeIds).hasSize(2);
            for (int index = 0; index < nodeIds.size(); index++) {
                String challengeId = JsonPath.read(body, "$.data[" + index + "].challenge_id");
                mvc.perform(as(get(API + "/courses/{c}/challenges/{ch}/window", course, challengeId)
                                .param("node_id", nodeIds.get(index)), Roles.COURSE_PROFESSOR, professor))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.from").value((Object) JsonPath.read(body, "$.data[" + index + "].from")))
                        .andExpect(jsonPath("$.data.until").value((Object) JsonPath.read(body, "$.data[" + index + "].until")));
            }
        }
    }

    @Nested
    @DisplayName("permisos")
    class Permissions {

        @Test
        @DisplayName("un profesor que no es dueño de la cohorte recibe 403")
        void notOwnerProfessor_isForbidden() throws Exception {
            windows("", Roles.COURSE_PROFESSOR, UUID.randomUUID()).andExpect(status().isForbidden());
        }

        @ParameterizedTest(name = "{0} recibe 403")
        @ValueSource(strings = {Roles.STUDENT, Roles.GESTOR})
        @DisplayName("los roles sin permiso de ventanas reciben 403")
        void rolesWithoutPermission_areForbidden(String role) throws Exception {
            windows("", role, UUID.randomUUID()).andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("un token de servicio recibe 403 aunque tenga el scope de la ventana de a uno")
        void serviceToken_isForbidden() throws Exception {
            mvc.perform(get(API + "/courses/" + course + "/challenges/windows")
                            .header("X-Principal-Type", "service")
                            .header("X-Organization-Id", TestOrganization.ID.toString())
                            .header("X-Service-Id", "challenge-service")
                            .header("X-Service-Scopes", RoadmapServiceScopes.RESTRICTIONS_READ))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("ADMIN entra sin chequeo de dueño")
        void admin_skipsOwnership() throws Exception {
            challengeNode(unit, loops, OCT_10, OCT_20);

            windows("", Roles.ADMIN, UUID.randomUUID()).andExpect(status().isOk())
                    .andExpect(jsonPath(CHALLENGE_IDS, contains(loops.toString())));
            verify(ownership, never()).isOwner(any(), any());
        }

        @Test
        @DisplayName("sin identidad responde 401")
        void anonymous_isUnauthorized() throws Exception {
            mvc.perform(get(API + "/courses/" + course + "/challenges/windows")).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("una cohorte de otra organización responde 404")
        void cohortOfAnotherOrganization_looksMissing() throws Exception {
            lenient().when(ownership.isInOrganization(course, TestOrganization.ID)).thenReturn(false);

            ownerWindows("").andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("dependencias caídas")
    class Dependencies {

        @Test
        @DisplayName("si Courses no responde las condiciones, responde 503")
        void coursesDown_isServiceUnavailable() throws Exception {
            challengeNode(unitOf(roadmap(false, false), UUID.randomUUID()), loops, OCT_10, OCT_20);
            restrictions().setUnavailable(true);

            ownerWindows("").andExpect(status().isServiceUnavailable());
        }

        @Test
        @DisplayName("si el Motor no responde, las ventanas salen con title null")
        void motorDown_keepsWindowsWithoutTitle() throws Exception {
            challengeNode(unit, loops, OCT_10, OCT_20);
            lenient().when(motor.lookupChallenges(anyList()))
                    .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("Motor caído")));

            ownerWindows("").andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].challenge_id").value(loops.toString()))
                    .andExpect(jsonPath("$.data[0].title").isEmpty());
        }
    }
}
