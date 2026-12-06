package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #457: al revivir la fila de un nodo reabierto se conserva la fecha real de
 * superación y no se toca el ledger. Ejercita el UPDATE nativo de verdad.
 */
@SpringBootTest
@Transactional
class CompletedNodeRestoreIntegrationTest {

    /** Fecha real de superación. */
    private static final Instant COMPLETED_AT = Instant.parse("2026-10-01T12:00:00Z");

    /** Momento de la baja lógica que dejó el nodo reabierto. */
    private static final Instant DELETED_AT = Instant.parse("2026-10-05T09:30:00Z");

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID roadmappedNode;

    /** Nodo real de un roadmap: la fila de completado tiene FK contra {@code node}. */
    @BeforeEach
    void setUp() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(UUID.randomUUID());
        roadmap.setName("Curso");
        roadmap.setPrimary(true);
        roadmap = roadmaps.saveAndFlush(roadmap);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setSortOrder(1);
        section = sections.saveAndFlush(section);
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Desafío");
        node.setSortOrder(1);
        roadmappedNode = nodes.saveAndFlush(node).getId();
    }

    @Test
    @DisplayName("revive la fila, deja deleted_at nulo y conserva completed_at")
    void restoreDeleted_shouldReviveTheRow_when_itKeepsTheOriginalDate() {
        UUID student = UUID.randomUUID();
        insertRow(student, OffsetDateTime.ofInstant(DELETED_AT, ZoneOffset.UTC));

        int revived = completedNodes.restoreDeleted(student, roadmappedNode, true);

        assertThat(revived).isEqualTo(1);
        Row row = rowOf(student);
        assertThat(row.deletedAt()).isNull();
        assertThat(row.completedAt()).isEqualTo(COMPLETED_AT);
        assertThat(row.crossUnitException()).isTrue();
    }

    @Test
    @DisplayName("una fila vigente no se toca y el UPDATE no revive nada")
    void restoreDeleted_shouldDoNothing_when_thereIsNoReopenedRow() {
        UUID student = UUID.randomUUID();
        insertRow(student, null);

        assertThat(completedNodes.restoreDeleted(student, roadmappedNode, true)).isZero();
        Row row = rowOf(student);
        assertThat(row.deletedAt()).isNull();
        assertThat(row.crossUnitException()).isFalse();
    }

    private void insertRow(UUID student, OffsetDateTime deletedAt) {
        jdbc.update("INSERT INTO completed_node (id, organization_id, student_id, node_id, "
                        + "entered_via_cross_unit_exception, completed_at, deleted_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), TestOrganization.ID, student, roadmappedNode, false,
                OffsetDateTime.ofInstant(COMPLETED_AT, ZoneOffset.UTC), deletedAt);
    }

    private Row rowOf(UUID student) {
        return jdbc.queryForObject("SELECT completed_at, deleted_at, entered_via_cross_unit_exception "
                        + "FROM completed_node WHERE student_id = ? AND node_id = ?",
                (rs, index) -> new Row(rs.getObject("completed_at", OffsetDateTime.class).toInstant(),
                        rs.getObject("deleted_at", OffsetDateTime.class) == null ? null
                                : rs.getObject("deleted_at", OffsetDateTime.class).toInstant(),
                        rs.getBoolean("entered_via_cross_unit_exception")),
                student, roadmappedNode);
    }

    /** Fila leída por JDBC, sin los filtros de JPA. */
    private record Row(Instant completedAt, Instant deletedAt, boolean crossUnitException) {
    }
}
