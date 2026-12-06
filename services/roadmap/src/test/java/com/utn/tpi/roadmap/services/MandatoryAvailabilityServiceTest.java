package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CourseSettingsEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.CourseSettingsRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias para {@link MandatoryAvailabilityService} (#252, Tema 11).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MandatoryAvailabilityServiceTest {

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private CourseSettingsRepository courseSettings;

    @Mock
    private CompletedNodeRepository completedNodes;

    @Mock
    private GateEvaluator evaluator;

    @Mock
    private GroupAccessService groupAccess;

    @Mock
    private MandatoryAvailabilityWriter writer;

    @Mock
    private StudentExceptionReader exceptions;

    private MandatoryAvailabilityService service;

    private final UUID courseId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new MandatoryAvailabilityService(
                roadmaps,
                courseSettings,
                completedNodes,
                evaluator,
                groupAccess,
                writer, exceptions
        );
    }

    @Test
    @DisplayName("Sin roadmaps vigentes devuelve todos los contadores en cero")
    void calculate_returnsZero_whenNoRoadmaps() {
        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.empty());

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryCompletedCount()).isZero();
        assertThat(counts.mandatoryAvailableCount()).isZero();
        assertThat(counts.optionalAvailableCount()).isZero();
    }

    @Test
    @DisplayName("Calcula disponibilidad en roadmap único respetando filtros y completados")
    void calculate_countsCompletedAndUnlocked_singlePrimaryRoadmap() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);
        roadmap.setArchived(false);

        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setVisible(true);

        List<NodeEntity> nodes = new ArrayList<>();

        // 1. Desafío obligatorio completado
        NodeEntity n1 = challengeNode(section, true, LivesPolicy.STANDARD);
        nodes.add(n1);

        // 2. Desafío obligatorio desbloqueado pero no completado
        NodeEntity n2 = challengeNode(section, true, LivesPolicy.STANDARD);
        when(evaluator.evaluate(eq(n2), eq(studentId), any())).thenReturn(
                GateEvaluation.allowed(n2.getChallengeId(), AttemptType.of(n2.getType(), n2.getLivesPolicy()), true, courseId, false));
        nodes.add(n2);

        // 3. Desafío obligatorio bloqueado por prerrequisito
        NodeEntity n3 = challengeNode(section, true, LivesPolicy.STANDARD);
        when(evaluator.evaluate(eq(n3), eq(studentId), any())).thenReturn(
                GateEvaluation.blocked(GateReason.PREREQUISITE_PENDING, n3.getChallengeId(),
                        AttemptType.of(n3.getType(), n3.getLivesPolicy()), true, courseId, false));
        nodes.add(n3);

        // 4. Desafío opcional desbloqueado
        NodeEntity n4 = challengeNode(section, false, LivesPolicy.STANDARD);
        when(evaluator.evaluate(eq(n4), eq(studentId), any())).thenReturn(
                GateEvaluation.allowed(n4.getChallengeId(), AttemptType.of(n4.getType(), n4.getLivesPolicy()), false, courseId, false));
        nodes.add(n4);

        // 5. Nodo límite (START)
        NodeEntity n5 = new NodeEntity();
        org.springframework.test.util.ReflectionTestUtils.setField(n5, "id", UUID.randomUUID());
        n5.setType(NodeType.START);
        n5.setSection(section);
        nodes.add(n5);

        // 6. Nodo de contenido (CONTENT)
        NodeEntity n6 = new NodeEntity();
        org.springframework.test.util.ReflectionTestUtils.setField(n6, "id", UUID.randomUUID());
        n6.setType(NodeType.CONTENT);
        n6.setSection(section);
        nodes.add(n6);

        // 7. Desafío de recuperación (LivesPolicy.RECOVERY)
        NodeEntity n7 = challengeNode(section, false, LivesPolicy.RECOVERY);
        nodes.add(n7);

        // 8. Desafío dado de baja por Motor (challengeUnavailable = true)
        NodeEntity n8 = challengeNode(section, true, LivesPolicy.STANDARD);
        n8.setChallengeUnavailable(true);
        nodes.add(n8);

        // 9. Desafío obligatorio encendido cuyo desafío sigue en borrador en el Motor: no cuenta
        NodeEntity n9 = challengeNode(section, true, LivesPolicy.STANDARD);
        n9.setChallengePublished(false);
        nodes.add(n9);

        section.setNodes(nodes);
        roadmap.setSections(List.of(section));

        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));
        when(completedNodes.findNodeIdsByStudentId(studentId)).thenReturn(List.of(n1.getId()));

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        // Completados obligatorios: n1 (1)
        assertThat(counts.mandatoryCompletedCount()).isEqualTo(1);
        // Disponibles obligatorios: n1 (completado) + n2 (desbloqueado) = 2
        assertThat(counts.mandatoryAvailableCount()).isEqualTo(2);
        // Disponibles opcionales: n4 (desbloqueado) = 1
        assertThat(counts.optionalAvailableCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Suma nodos de múltiples roadmaps si multiple_roadmaps_allowed está encendido")
    void calculate_respectsMultipleRoadmapsAllowed() {
        CourseSettingsEntity settings = new CourseSettingsEntity(courseId);
        settings.setMultipleRoadmapsAllowed(true);
        when(courseSettings.findById(courseId)).thenReturn(Optional.of(settings));

        RoadmapEntity r1 = new RoadmapEntity();
        r1.setCourseCohortId(courseId);
        r1.setPrimary(true);
        SectionEntity s1 = new SectionEntity();
        s1.setRoadmap(r1);
        s1.setVisible(true);
        NodeEntity n1 = challengeNode(s1, true, LivesPolicy.STANDARD);
        s1.setNodes(List.of(n1));
        r1.setSections(List.of(s1));

        RoadmapEntity r2 = new RoadmapEntity();
        r2.setCourseCohortId(courseId);
        r2.setPrimary(false);
        SectionEntity s2 = new SectionEntity();
        s2.setRoadmap(r2);
        s2.setVisible(true);
        NodeEntity n2 = challengeNode(s2, true, LivesPolicy.STANDARD);
        when(evaluator.evaluate(eq(n2), eq(studentId), any())).thenReturn(
                GateEvaluation.allowed(n2.getChallengeId(), AttemptType.of(n2.getType(), n2.getLivesPolicy()), true, courseId, false));
        s2.setNodes(List.of(n2));
        r2.setSections(List.of(s2));

        when(roadmaps.findAllByCourseCohortId(courseId)).thenReturn(List.of(r1, r2));
        when(completedNodes.findNodeIdsByStudentId(studentId)).thenReturn(List.of(n1.getId()));

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryCompletedCount()).isEqualTo(1);
        assertThat(counts.mandatoryAvailableCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Omite unidades ocultas al calcular disponibilidad")
    void calculate_skipsHiddenSections() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);

        SectionEntity hiddenSection = new SectionEntity();
        hiddenSection.setRoadmap(roadmap);
        hiddenSection.setVisible(false);

        NodeEntity node = challengeNode(hiddenSection, true, LivesPolicy.STANDARD);
        hiddenSection.setNodes(List.of(node));
        roadmap.setSections(List.of(hiddenSection));

        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryCompletedCount()).isZero();
        assertThat(counts.mandatoryAvailableCount()).isZero();
    }

    @Test
    @DisplayName("Omite una zona visible de una unidad oculta al calcular disponibilidad (T-58.2)")
    void calculate_skipsVisibleZonesOfHiddenUnits() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);

        SectionEntity hiddenUnit = new SectionEntity();
        hiddenUnit.setRoadmap(roadmap);
        hiddenUnit.setVisible(false);
        SectionEntity zone = new SectionEntity();
        zone.setRoadmap(roadmap);
        zone.setVisible(true);
        zone.setParentSection(hiddenUnit);

        NodeEntity node = challengeNode(zone, true, LivesPolicy.STANDARD);
        zone.setNodes(List.of(node));
        roadmap.setSections(List.of(hiddenUnit, zone));

        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));
        when(completedNodes.findNodeIdsByStudentId(studentId)).thenReturn(List.of(node.getId()));

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryCompletedCount()).isZero();
        assertThat(counts.mandatoryAvailableCount()).isZero();
        verify(evaluator, never()).evaluate(eq(node), eq(studentId), any());
    }

    @Test
    @DisplayName("Omite nodos fuera de la ventana del nodo al calcular disponibilidad")
    void calculate_skipsNodesOutsideTheirWindow() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setVisible(true);

        NodeEntity open = challengeNode(section, true, LivesPolicy.STANDARD);
        when(evaluator.evaluate(eq(open), eq(studentId), any())).thenReturn(
                GateEvaluation.allowed(open.getChallengeId(), AttemptType.of(open.getType(), open.getLivesPolicy()), true, courseId, false));
        NodeEntity future = challengeNode(section, true, LivesPolicy.STANDARD);
        future.setAvailableFrom(Instant.now().plusSeconds(3600));
        NodeEntity past = challengeNode(section, true, LivesPolicy.STANDARD);
        past.setAvailableUntil(Instant.now().minusSeconds(3600));

        section.setNodes(List.of(open, future, past));
        roadmap.setSections(List.of(section));

        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));
        when(completedNodes.findNodeIdsByStudentId(studentId)).thenReturn(List.of());

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryAvailableCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Una sección fuera de su ventana conserva lo ya completado")
    void calculate_keepsCompletedNodesOutsideTheirWindow() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        roadmap.setPrimary(true);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setVisible(true);
        section.setAvailableUntil(Instant.now().minusSeconds(3600));

        NodeEntity completed = challengeNode(section, true, LivesPolicy.STANDARD);
        section.setNodes(List.of(completed));
        roadmap.setSections(List.of(section));

        when(courseSettings.findById(courseId)).thenReturn(Optional.empty());
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));
        when(completedNodes.findNodeIdsByStudentId(studentId)).thenReturn(List.of(completed.getId()));

        MandatoryAvailabilityService.AvailabilityCounts counts = service.calculate(courseId, studentId);

        assertThat(counts.mandatoryCompletedCount()).isEqualTo(1);
        assertThat(counts.mandatoryAvailableCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Reintenta una vez con una transacción nueva si dos recálculos crean la fila a la vez")
    void checkAndEmit_retriesOnceAfterUniqueRace() {
        doThrow(uniqueRace()).doNothing().when(writer).write(eq(courseId), eq(studentId), any());

        service.checkAndEmit(courseId, studentId);

        verify(writer, times(2)).write(eq(courseId), eq(studentId), any());
    }

    @Test
    @DisplayName("Propaga una violación de integridad que no es el unique de disponibilidad")
    void checkAndEmit_propagatesOtherIntegrityViolations() {
        DataIntegrityViolationException failure = new DataIntegrityViolationException("otra restricción",
                new org.hibernate.exception.ConstraintViolationException(
                        "foreign key", new SQLException("fk"), "fk_student_course"));
        doThrow(failure).when(writer).write(eq(courseId), eq(studentId), any());

        assertThatThrownBy(() -> service.checkAndEmit(courseId, studentId)).isSameAs(failure);

        verify(writer, times(1)).write(eq(courseId), eq(studentId), any());
    }

    private static DataIntegrityViolationException uniqueRace() {
        SQLException sql = new SQLException("duplicate key");
        org.hibernate.exception.ConstraintViolationException cause =
                new org.hibernate.exception.ConstraintViolationException(
                        "duplicate key", sql, "uq_student_mandatory_availability");
        return new DataIntegrityViolationException("duplicate key", cause);
    }

    private NodeEntity challengeNode(SectionEntity section, boolean mandatory, LivesPolicy livesPolicy) {
        NodeEntity node = new NodeEntity();
        org.springframework.test.util.ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setType(NodeType.THEORETICAL_CHALLENGE);
        node.setChallengeId(UUID.randomUUID());
        node.setMandatory(mandatory);
        node.setLivesPolicy(livesPolicy);
        node.setAvailable(true);
        node.setChallengeUnavailable(false);
        node.setSection(section);
        return node;
    }
    @Test
    void individualExtensionChangesMandatoryCountsUntilRevoked() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseId);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        NodeEntity activity = challengeNode(section, true, LivesPolicy.STANDARD);
        activity.setAvailableUntil(Instant.now().minusSeconds(3600));
        section.setNodes(List.of(activity));
        roadmap.setSections(List.of(section));
        when(roadmaps.findByCourseCohortIdAndPrimaryTrue(courseId)).thenReturn(Optional.of(roadmap));
        PrerequisiteService prerequisites = mock(PrerequisiteService.class);
        SectionPrerequisiteService units = mock(SectionPrerequisiteService.class);
        when(prerequisites.isSatisfied(any(), any())).thenReturn(true);
        when(units.isSatisfied(any(), any())).thenReturn(true);
        StudentNodeExceptionEntity exception = StudentNodeExceptionEntity.builder()
                .nodeId(activity.getId()).availableUntil(Instant.now().plusSeconds(3600)).build();
        when(exceptions.forNodes(courseId, studentId, List.of(activity.getId())))
                .thenReturn(Map.of(activity.getId(), exception), Map.of());
        MandatoryAvailabilityService actual = new MandatoryAvailabilityService(roadmaps, courseSettings,
                completedNodes, new GateEvaluator(prerequisites, units), groupAccess, writer, exceptions);

        assertThat(actual.calculate(courseId, studentId).mandatoryAvailableCount()).isEqualTo(1);
        assertThat(actual.calculate(courseId, studentId).mandatoryAvailableCount()).isZero();
    }

}
