package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.StudentMandatoryAvailabilityEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventEntity;
import com.utn.tpi.roadmap.events.outbox.OutboxEventRepository;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifica contra la base real que el recálculo abre su propia transacción y
 * deja el evento en {@code outbox_event}, y que la deduplicación por contadores
 * evita una segunda emisión (#252).
 */
@SpringBootTest
class MandatoryAvailabilityOutboxIntegrationTest {

    /** Recálculo con transacción por estudiante. */
    @Autowired
    private MandatoryAvailabilityRecalculator recalculator;

    /** Persistencia del estado deduplicado. */
    @Autowired
    private StudentMandatoryAvailabilityRepository availability;

    /** Outbox transaccional. */
    @Autowired
    private OutboxEventRepository outbox;

    /** Roadmaps de la cohorte. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Secciones del roadmap. */
    @Autowired
    private SectionRepository sections;

    /** Nodos del roadmap. */
    @Autowired
    private NodeRepository nodes;

    /** Matrículas. */
    @Autowired
    private StudentCourseRepository studentCourses;

    @Test
    void recalculateStudentWritesOutboxOnceAndDeduplicates() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        seedChallenge(courseCohortId, studentId);

        recalculator.recalculateStudent(courseCohortId, studentId);

        StudentMandatoryAvailabilityEntity state = availability
                .findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertThat(state.getMandatoryAvailableCount()).isEqualTo(1);
        assertThat(eventsFor(studentId)).hasSize(1);

        recalculator.recalculateStudent(courseCohortId, studentId);

        assertThat(eventsFor(studentId)).hasSize(1);
    }

    private List<OutboxEventEntity> eventsFor(UUID studentId) {
        return outbox.findAll().stream()
                .filter(event -> OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED
                        .equals(event.getEventType()))
                .filter(event -> studentId.equals(event.getAggregateId()))
                .toList();
    }

    private void seedChallenge(UUID courseCohortId, UUID studentId) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setName(RoadmapEntity.PRIMARY_NAME);
        roadmap.setPrimary(true);
        roadmaps.saveAndFlush(roadmap);

        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad 1");
        section.setSortOrder(1);
        section.setVisible(true);
        sections.saveAndFlush(section);

        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(NodeType.THEORETICAL_CHALLENGE);
        node.setName("Desafío 1");
        node.setSortOrder(1);
        node.setChallengeId(UUID.randomUUID());
        node.setMandatory(true);
        node.setLivesPolicy(LivesPolicy.STANDARD);
        node.setAvailable(true);
        nodes.saveAndFlush(node);

        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseCohortId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        studentCourses.saveAndFlush(enrollment);
    }
}
