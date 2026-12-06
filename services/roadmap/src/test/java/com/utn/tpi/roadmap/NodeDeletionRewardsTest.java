package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * La baja de un nodo o unidad retira el aprobado y conserva el XP; un evento
 * del Motor no toca roadmaps archivados.
 */
@SpringBootTest
@Transactional
class NodeDeletionRewardsTest {

    @Autowired
    private GraphService graph;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private CompletedNodeRepository completed;

    @Autowired
    private XpMovementRepository movements;

    private UUID cohort;

    private SectionEntity section;

    private NodeEntity node;

    @BeforeEach
    void setUp() {
        cohort = UUID.randomUUID();
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setName("Curso");
        roadmap.setPrimary(true);
        roadmap = roadmaps.save(roadmap);
        section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        section = sections.save(section);
        node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Desafio");
        node.setSortOrder(1);
        node.setChallengeId(UUID.randomUUID());
        node.setAvailable(true);
        node = nodes.save(node);
    }

    @Test
    @DisplayName("la baja del nodo retira el aprobado y conserva el XP")
    void deleteNode_dropsTheApproval_and_keepsTheXp() {
        UUID student = UUID.randomUUID();
        completed.save(CompletedNodeEntity.builder().studentId(student).nodeId(node.getId()).build());
        XpMovementEntity xp = movements.save(movementOf(student));

        graph.deleteNode(node.getId());

        assertFalse(completed.existsByStudentIdAndNodeId(student, node.getId()));
        assertTrue(movements.findById(xp.getId()).isPresent());
    }

    @Test
    @DisplayName("la baja de la unidad retira el aprobado de sus nodos")
    void deleteSection_dropsTheApprovals_ofItsNodes() {
        UUID student = UUID.randomUUID();
        completed.save(CompletedNodeEntity.builder().studentId(student).nodeId(node.getId()).build());

        graph.deleteSection(section.getId());

        assertFalse(completed.existsByStudentIdAndNodeId(student, node.getId()));
    }

    @Test
    @DisplayName("el UPDATE de bajas retira el aprobado del nodo indicado")
    void softDeleteByNodeIds_dropsTheApproval() {
        UUID student = UUID.randomUUID();
        completed.save(CompletedNodeEntity.builder().studentId(student).nodeId(node.getId()).build());

        int dropped = completed.softDeleteByNodeIds(java.util.List.of(node.getId()));

        assertEquals(1, dropped);
        assertFalse(completed.existsByStudentIdAndNodeId(student, node.getId()));
    }

    @Test
    @DisplayName("un desafio archivado en el Motor no cambia un roadmap archivado")
    void markChallengeUnavailable_skipsArchivedRoadmaps() {
        RoadmapEntity archived = new RoadmapEntity();
        archived.setCourseCohortId(UUID.randomUUID());
        archived.setName("Cerrado");
        archived.setPrimary(true);
        archived.setArchived(true);
        archived = roadmaps.save(archived);
        SectionEntity sectionOfArchived = new SectionEntity();
        sectionOfArchived.setRoadmap(archived);
        sectionOfArchived.setName("Unidad");
        sectionOfArchived.setSortOrder(1);
        sectionOfArchived = sections.save(sectionOfArchived);
        NodeEntity archivedNode = new NodeEntity();
        archivedNode.setSection(sectionOfArchived);
        archivedNode.setType(NodeType.PRACTICAL_CHALLENGE);
        archivedNode.setName("Archivado");
        archivedNode.setSortOrder(1);
        archivedNode.setChallengeId(UUID.randomUUID());
        archivedNode.setAvailable(true);
        archivedNode = nodes.save(archivedNode);

        int affected = graph.markChallengeUnavailable(archivedNode.getChallengeId(), UUID.randomUUID());

        assertEquals(0, affected);
        assertTrue(nodes.findById(archivedNode.getId()).orElseThrow().isAvailable());
    }

    private XpMovementEntity movementOf(UUID student) {
        return XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(cohort)
                .studentId(student)
                .challengeId(node.getChallengeId())
                .xp(100)
                .countedInCourse(true)
                .postPassRepeat(false)
                .nodeId(node.getId())
                .build();
    }
}
