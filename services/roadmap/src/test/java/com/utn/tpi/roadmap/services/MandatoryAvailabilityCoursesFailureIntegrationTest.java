package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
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
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Con el roadmap por comisión activo, si Courses no responde el recálculo no
 * debe asumir acceso ni emitir un conteo inflado (#252).
 */
@SpringBootTest
class MandatoryAvailabilityCoursesFailureIntegrationTest {

    /** Recálculo con transacción por estudiante. */
    @Autowired
    private MandatoryAvailabilityRecalculator recalculator;

    /** Registro de resultados del Motor. */
    @Autowired
    private ProgressService progressService;

    /** Nodos completados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    /** Doble de restricciones de Courses para simular la caída. */
    @Autowired
    private InMemoryCourseRestrictionsClient restrictions;

    /** Estado deduplicado. */
    @Autowired
    private StudentMandatoryAvailabilityRepository availability;

    /** Outbox transaccional. */
    @Autowired
    private OutboxEventRepository outbox;

    /** Roadmaps. */
    @Autowired
    private RoadmapRepository roadmaps;

    /** Secciones. */
    @Autowired
    private SectionRepository sections;

    /** Nodos. */
    @Autowired
    private NodeRepository nodes;

    /** Matrículas. */
    @Autowired
    private StudentCourseRepository studentCourses;

    @AfterEach
    void resetStub() {
        restrictions.reset();
    }

    @Test
    void coursesFailureDoesNotEmitAvailability() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        seedChallenge(courseCohortId, studentId);
        restrictions.setUnavailable(true);

        assertThatThrownBy(() -> recalculator.recalculateStudent(courseCohortId, studentId))
                .isInstanceOf(RuntimeException.class);

        assertThat(availability.findByCourseCohortIdAndStudentId(courseCohortId, studentId)).isEmpty();
        assertThat(eventsFor(studentId)).isEmpty();
    }

    @Test
    void unresolvedSectionIsNotCountedAsAvailable() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        NodeEntity node = seedChallenge(courseCohortId, studentId);
        restrictions.markMissing(node.getSection().getCourseSectionId());

        recalculator.recalculateStudent(courseCohortId, studentId);

        StudentMandatoryAvailabilityEntity state = availability
                .findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertThat(state.getMandatoryAvailableCount()).isZero();
        assertThat(state.getOptionalAvailableCount()).isZero();
    }

    @Test
    void recordResultCommitSurvivesAvailabilityFailure() {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        NodeEntity node = seedChallenge(courseCohortId, studentId);
        restrictions.setUnavailable(true);

        progressService.recordResult(UUID.randomUUID(), new ChallengeResult(
                courseCohortId, studentId, node.getChallengeId(), 40, true, true, node.getId(), 100, null));

        StudentCourseEntity enrollment = studentCourses
                .findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertThat(enrollment.getTotalXp()).isEqualTo(40);
        assertThat(completedNodes.existsByStudentIdAndNodeId(studentId, node.getId())).isTrue();
        assertThat(availability.findByCourseCohortIdAndStudentId(courseCohortId, studentId)).isEmpty();
        assertThat(eventsFor(studentId)).isEmpty();
    }

    private List<OutboxEventEntity> eventsFor(UUID studentId) {
        return outbox.findAll().stream()
                .filter(event -> OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED
                        .equals(event.getEventType()))
                .filter(event -> studentId.equals(event.getAggregateId()))
                .toList();
    }

    private NodeEntity seedChallenge(UUID courseCohortId, UUID studentId) {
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
        section.setCourseSectionId(UUID.randomUUID());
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
        return node;
    }
}
