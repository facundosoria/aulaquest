package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every route a service can reach, called with the organization of the token against rows of
 * another one. The Courses guard is stubbed open on purpose: the 404 has to come from the
 * persisted rows, because the row guard of the starter always lets a service through.
 */
@SpringBootTest
class ServiceOrganizationIsolationTest {

    /** Private API prefix. */
    private static final String API = "/api/roadmap";

    /** Organization that owns the rows. */
    private static final UUID OWNER = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    /** Organization of the calling service in the isolation cases. */
    private static final UUID CALLER = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    /** Scope of the cohort progress routes. */
    private static final String PROGRESS_SCOPE = "roadmap.progress.read";

    /** Scope of the student health route. */
    private static final String HEALTH_SCOPE = "roadmap.health.read";

    /** Scope of the eligibility route. */
    private static final String GATE_SCOPE = "roadmap.gate.read";

    /** Scope of the challenge window route. */
    private static final String WINDOW_SCOPE = "roadmap.restrictions.read";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graphService;

    @Autowired
    private RoadmapRepository roadmaps;

    /** Courses visibility, open so it cannot hide a leak. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Lives from Inventory. */
    @MockitoBean
    private InventoryClient inventory;

    /** Groups from Courses. */
    @MockitoBean
    private CourseGroupsClient groups;

    /** Restrictions from Courses. */
    @MockitoBean
    private CourseRestrictionsClient restrictions;

    /** Participants from Courses. */
    @MockitoBean
    private CourseParticipantsClient participants;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private UUID roadmapId;

    private UUID nodeId;

    @BeforeEach
    void courseOfTheOwner() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isInOrganization(any(UUID.class), any(UUID.class))).thenReturn(true);
        OrganizationContext.withOrganization(OWNER, () -> {
            UUID section = graphService.createSection(course, new SectionRequest("Unidad", 1)).id();
            roadmapId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
            nodeId = graphService.createNode(section, new NodeRequest(NodeType.CONTENT, "Lectura", 1, null, true,
                    LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null)).id();
        });
    }

    /** Control: without it, every 404 below could come from a broken fixture. */
    @Test
    void theOwnerOrganizationReadsItsProgress() throws Exception {
        call(API + "/courses/" + course + "/progress", OWNER, PROGRESS_SCOPE).andExpect(status().isOk());
        call(API + "/roadmaps/" + roadmapId + "/progress", OWNER, PROGRESS_SCOPE).andExpect(status().isOk());
    }

    @Test
    void courseProgressOfAnotherOrganizationAnswersLikeAMissingCourse() throws Exception {
        assertLooksMissing(API + "/courses/%s/progress", course, PROGRESS_SCOPE);
    }

    @Test
    void studentHealthOfAnotherOrganizationAnswersLikeAMissingCourse() throws Exception {
        assertLooksMissing(API + "/courses/%s/students/" + student + "/health", course, HEALTH_SCOPE);
    }

    @Test
    void roadmapProgressOfAnotherOrganizationAnswersLikeAMissingRoadmap() throws Exception {
        assertLooksMissing(API + "/roadmaps/%s/progress", roadmapId, PROGRESS_SCOPE);
    }

    @Test
    void eligibilityOfAnotherOrganizationAnswersLikeAMissingNode() throws Exception {
        assertLooksMissing(API + "/courses/" + course + "/students/" + student + "/nodes/%s/eligibility",
                nodeId, GATE_SCOPE);
    }

    @Test
    void challengeWindowOfAnotherOrganizationAnswersLikeAMissingNode() throws Exception {
        assertLooksMissing(API + "/courses/" + course + "/challenges/" + UUID.randomUUID()
                + "/window?node_id=%s", nodeId, WINDOW_SCOPE);
    }

    private void assertLooksMissing(String template, UUID foreignId, String scope) throws Exception {
        String foreign = code(call(template.formatted(foreignId), CALLER, scope));
        String missing = code(call(template.formatted(UUID.randomUUID()), CALLER, scope));

        assertThat(foreign).isEqualTo(missing);
    }

    private static String code(ResultActions result) throws Exception {
        String body = result.andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.code");
    }

    private ResultActions call(String path, UUID organizationId, String scope) throws Exception {
        return mvc.perform(get(path)
                .header("X-Principal-Type", "service")
                .header("X-Organization-Id", organizationId.toString())
                .header("X-Service-Id", "backoffice-service")
                .header("X-Service-Scopes", "MS," + scope));
    }
}
