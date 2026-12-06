package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Completados y lecturas del dashboard acotados a un rango [desde, hasta) (#355).
 * Las fechas se fijan por SQL porque completed_at y read_at las pone Hibernate al guardar.
 */
@SpringBootTest
@Transactional
class DashboardCompletionsBetweenIntegrationTest {
    /** Inicio inclusivo del rango: 1/10 00:00 en Argentina. */
    private static final Instant FROM = Instant.parse("2026-10-01T03:00:00Z");
    /** Fin exclusivo del rango: 1/11 00:00 en Argentina. */
    private static final Instant TO = Instant.parse("2026-11-01T03:00:00Z");
    /** Instante a mitad del rango. */
    private static final Instant MID = Instant.parse("2026-10-15T12:00:00Z");

    @Autowired
    private CompletedNodeRepository completed;
    @Autowired
    private ContentReadingRepository readings;
    @Autowired
    private NodeRepository nodes;
    @Autowired
    private SectionRepository sections;
    @Autowired
    private RoadmapRepository roadmaps;
    @Autowired
    private JdbcTemplate jdbc;

    /** Nodo real del escenario: content_reading tiene clave foránea a node. */
    private UUID node;
    /** Alumno de la muestra. */
    private UUID student;

    /** Crea roadmap, sección y nodo para respetar las claves foráneas. */
    @BeforeEach
    void setUp() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(UUID.randomUUID());
        roadmap.setName("Principal");
        roadmap.setPrimary(true);
        roadmap = roadmaps.save(roadmap);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad 1");
        section.setSortOrder(1);
        section = sections.save(section);
        NodeEntity entity = new NodeEntity();
        entity.setSection(section);
        entity.setName("Nodo");
        entity.setType(NodeType.THEORETICAL_CHALLENGE);
        entity.setSortOrder(1);
        node = nodes.save(entity).getId();
        student = UUID.randomUUID();
    }

    /** Completados de nodos de desafío. */
    @Nested
    class Completions {
        /** El primer instante del rango está incluido. */
        @Test
        void includesTheFirstInstant() {
            completeAt(student, FROM);
            assertThat(between(student)).hasSize(1);
        }

        /** El fin es exclusivo: la medianoche siguiente queda afuera. */
        @Test
        void excludesTheEndInstant() {
            completeAt(student, TO);
            assertThat(between(student)).isEmpty();
        }

        /** Un completado anterior al rango no cuenta. */
        @Test
        void excludesCompletionsBeforeTheRange() {
            completeAt(student, FROM.minusSeconds(1));
            assertThat(between(student)).isEmpty();
        }

        /** Devuelve el par alumno-nodo, igual que la consulta sin rango. */
        @Test
        void returnsStudentAndNode() {
            completeAt(student, MID);
            assertThat(between(student).getFirst()).containsExactly(student, node);
        }

        /** Un alumno fuera de la muestra no aparece aunque haya completado en el rango. */
        @Test
        void ignoresStudentsOutsideTheSample() {
            completeAt(UUID.randomUUID(), MID);
            assertThat(between(student)).isEmpty();
        }

        /** Un completado con baja lógica no cuenta. */
        @Test
        void ignoresSoftDeletedCompletions() {
            UUID id = completeAt(student, MID);
            jdbc.update("UPDATE completed_node SET deleted_at = ? WHERE id = ?", Timestamp.from(TO), id);
            assertThat(between(student)).isEmpty();
        }

        private List<Object[]> between(UUID who) {
            return completed.findDashboardCompletionsBetween(List.of(node), List.of(who), FROM, TO);
        }
    }

    /** Lecturas de nodos de contenido. */
    @Nested
    class Readings {
        /** Una lectura dentro del rango cuenta. */
        @Test
        void includesReadingsInsideTheRange() {
            readAt(MID);
            assertThat(between()).hasSize(1);
        }

        /** Una lectura en el fin exclusivo no cuenta. */
        @Test
        void excludesTheEndInstant() {
            readAt(TO);
            assertThat(between()).isEmpty();
        }

        /** Una lectura anterior al rango no cuenta. */
        @Test
        void excludesReadingsBeforeTheRange() {
            readAt(FROM.minusSeconds(1));
            assertThat(between()).isEmpty();
        }

        private List<Object[]> between() {
            return readings.findDashboardReadingsBetween(List.of(node), List.of(student), FROM, TO);
        }
    }

    private UUID completeAt(UUID who, Instant instant) {
        CompletedNodeEntity saved = completed.saveAndFlush(
                CompletedNodeEntity.builder().studentId(who).nodeId(node).build());
        jdbc.update("UPDATE completed_node SET completed_at = ? WHERE id = ?", Timestamp.from(instant), saved.getId());
        return saved.getId();
    }

    private void readAt(Instant instant) {
        ContentReadingEntity saved = readings.saveAndFlush(
                ContentReadingEntity.builder().studentId(student).nodeId(node).build());
        jdbc.update("UPDATE content_reading SET read_at = ? WHERE id = ?", Timestamp.from(instant), saved.getId());
    }
}
