package com.utn.tpi.roadmap;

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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Selección de nodos y errores de la ventana de disponibilidad con el repositorio real.
 */
@SpringBootTest
class ChallengeWindowIntegrationTest {

    private static final String API = "/api/roadmap";
    private static final String ALTERNATE_FROM = "2026-10-16T08:00:00Z";
    private static final String PRIMARY_FROM = "2026-10-15T08:00:00Z";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    private MockMvc mvc;

    private final UUID courseCohortId = UUID.randomUUID();

    private UUID challengeId;

    private UUID alternateNodeId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        challengeId = UUID.randomUUID();
        alternateNodeId = createNode("Alternativo", false, 1, ALTERNATE_FROM);
    }

    private UUID createNode(String roadmapName, boolean primary, int sectionOrder, String availableFrom) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setName(roadmapName);
        roadmap.setPrimary(primary);
        roadmap = roadmaps.save(roadmap);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(sectionOrder);
        section = sections.save(section);
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Desafío");
        node.setSortOrder(1);
        node.setChallengeId(challengeId);
        node.setAvailableFrom(Instant.parse(availableFrom));
        return nodes.save(node).getId();
    }

    @Test
    @DisplayName("un node_id inexistente responde 404 con Problem Details")
    void unknownNodeIdReturnsProblemDetails() throws Exception {
        UUID unknownNodeId = UUID.randomUUID();

        mvc.perform(windowRequest().param("node_id", unknownNodeId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"))
                .andExpect(jsonPath("$.params.nodeId").value(unknownNodeId.toString()));
    }

    @Test
    @DisplayName("sin node_id prioriza el roadmap principal aunque su unidad tenga mayor orden")
    void prefersPrimaryCandidate() throws Exception {
        createNode("Principal", true, 2, PRIMARY_FROM);

        mvc.perform(windowRequest())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value(PRIMARY_FROM));
        mvc.perform(windowRequest().param("node_id", alternateNodeId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value(ALTERNATE_FROM));
    }

    @Test
    @DisplayName("sin candidato en el roadmap principal usa el candidato alternativo")
    void fallsBackToAlternateCandidate() throws Exception {
        RoadmapEntity primary = new RoadmapEntity();
        primary.setCourseCohortId(courseCohortId);
        primary.setPrimary(true);
        roadmaps.save(primary);

        mvc.perform(windowRequest())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value(ALTERNATE_FROM));
    }

    private MockHttpServletRequestBuilder windowRequest() {
        return get(API + "/courses/{courseCohortId}/challenges/{challengeId}/window",
                courseCohortId, challengeId)
                .header("X-Principal-Type", "service")
                .header("X-Organization-Id", TestOrganization.ID.toString())
                .header("X-Service-Id", "challenge-service")
                .header("X-Service-Scopes", "roadmap.restrictions.read");
    }
}
