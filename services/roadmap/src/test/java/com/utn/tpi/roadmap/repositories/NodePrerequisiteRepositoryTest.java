package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Real repository queries after Flyway, including the reverse endpoint and soft-delete restriction. */
@SpringBootTest
@Transactional
class NodePrerequisiteRepositoryTest {

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID required;

    private UUID first;

    private UUID second;

    private UUID unrelated;

    @BeforeEach
    void insertNodes() {
        UUID roadmap = UUID.randomUUID();
        UUID section = UUID.randomUUID();
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, organization_id, archived, created_at, is_primary, name) "
                + "VALUES (?, ?, ?, FALSE, CURRENT_TIMESTAMP, TRUE, 'Reverse lookup')",
                roadmap, UUID.randomUUID(), TestOrganization.ID);
        jdbc.update("INSERT INTO section (id, roadmap_id, name, sort_order, created_at) "
                + "VALUES (?, ?, 'Unit', 1, CURRENT_TIMESTAMP)", section, roadmap);
        required = node(section, 1);
        first = node(section, 2);
        second = node(section, 3);
        unrelated = node(section, 4);
    }

    @Test
    void reverseLookupFindsAllActiveDependentsAndExcludesDeletedEdges() {
        NodePrerequisiteEntity one = edge(first, required);
        NodePrerequisiteEntity two = edge(second, required);
        NodePrerequisiteEntity deleted = edge(unrelated, required);
        deleted.softDelete();
        prerequisites.saveAndFlush(deleted);

        assertThat(prerequisites.findByPrerequisiteNodeId(required))
                .extracting(NodePrerequisiteEntity::getId).containsExactlyInAnyOrder(one.getId(), two.getId());
    }

    @Test
    void forwardAndReverseLookupsKeepTheirDirection() {
        NodePrerequisiteEntity incoming = edge(first, required);
        NodePrerequisiteEntity outgoing = edge(required, second);
        edge(unrelated, second);

        assertThat(prerequisites.findByPrerequisiteNodeId(required))
                .extracting(NodePrerequisiteEntity::getId).containsExactly(incoming.getId());
        assertThat(prerequisites.findByNodeId(required))
                .extracting(NodePrerequisiteEntity::getId).containsExactly(outgoing.getId());
        assertThat(prerequisites.findByPrerequisiteNodeId(UUID.randomUUID())).isEmpty();
    }

    @Test
    void touchingBatchFindsBothEndpointsOnceAndSeparatesDeletedEdges() {
        NodePrerequisiteEntity incoming = edge(first, required);
        NodePrerequisiteEntity outgoing = edge(required, second);
        NodePrerequisiteEntity deleted = edge(second, first);
        deleted.softDelete();
        prerequisites.saveAndFlush(deleted);
        edge(unrelated, second);
        List<UUID> batch = List.of(required, first);

        assertThat(prerequisites.findActiveTouching(batch))
                .extracting(NodePrerequisiteEntity::getId).containsExactlyInAnyOrder(incoming.getId(), outgoing.getId());
        assertThat(prerequisites.findDeletedTouching(batch))
                .extracting(NodePrerequisiteEntity::getId).containsExactly(deleted.getId());
    }

    @Test
    void restoringAnEdgeMakesItVisibleToReverseLookupAgain() {
        NodePrerequisiteEntity deleted = edge(first, required);
        deleted.softDelete();
        prerequisites.saveAndFlush(deleted);
        assertThat(prerequisites.findByPrerequisiteNodeId(required)).isEmpty();

        List<NodePrerequisiteEntity> restorable = prerequisites.findDeletedTouching(List.of(required));
        assertThat(restorable).hasSize(1);
        restorable.forEach(NodePrerequisiteEntity::softRestore);
        prerequisites.saveAllAndFlush(restorable);

        assertThat(prerequisites.findByPrerequisiteNodeId(required))
                .extracting(NodePrerequisiteEntity::getId).containsExactly(deleted.getId());
        assertThat(prerequisites.findDeletedTouching(List.of(required))).isEmpty();
    }

    private NodePrerequisiteEntity edge(UUID node, UUID prerequisite) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(node);
        edge.setPrerequisiteNodeId(prerequisite);
        return prerequisites.saveAndFlush(edge);
    }

    private UUID node(UUID section, int order) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO node (id, section_id, type, name, sort_order, created_at) "
                + "VALUES (?, ?, 'CONTENT', 'Reading', ?, CURRENT_TIMESTAMP)", id, section, order);
        return id;
    }
}
