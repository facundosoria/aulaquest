package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * El Gate consulta Courses, Backoffice y Accounting. Mientras alguno responde no
 * puede retener una conexión de la base, y los corto circuitos del Gate siguen
 * evitando las llamadas que no hacen falta.
 */
@SpringBootTest
class GateOutsideTransactionTest {

    private static final String PARTICIPANTS = "participantes";

    private static final String PARAMETERS = "parámetros";

    private static final String AI_POLICY = "política de IA";

    private static final String RESTRICTIONS = "restricciones";

    private static final String LIVES = "vidas";

    @Autowired
    private GateService gate;

    @Autowired
    private InMemoryCourseParticipantsClient participants;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    /** Restricciones de Courses, simuladas para observar cada lectura. */
    @MockitoBean
    private CourseRestrictionsClient restrictions;

    /** Vidas de Accounting, simuladas para observar cada lectura. */
    @MockitoBean
    private InventoryClient inventory;

    /** Política de IA de Courses, simulada para observar cada lectura. */
    @MockitoBean
    private CourseAiPolicyClient aiPolicy;

    /** Parámetros efectivos, simulados: su lectura remota vive detrás de este servicio. */
    @MockitoBean
    private EffectiveCourseParameterService parameters;

    /** Recálculo posterior a la matrícula: corre después del pull y no es parte del Gate. */
    @MockitoBean
    private MandatoryAvailabilityEvents mandatoryAvailability;

    /** Cohorte nueva en cada escenario. */
    private final UUID cohort = UUID.randomUUID();

    /** Alumno del escenario. */
    private final UUID student = UUID.randomUUID();

    /** Sección de Courses que ancla la unidad. */
    private final UUID courseSection = UUID.randomUUID();

    /** Orígenes consultados, en orden. */
    private final List<String> reads = new ArrayList<>();

    /** Orígenes consultados con una transacción abierta. */
    private final List<String> readsInATransaction = new ArrayList<>();

    @BeforeEach
    void observeTheReads() {
        participants.reset();
        participants.onRead(() -> observe(PARTICIPANTS));
        when(restrictions.restrictionsOf(any())).thenAnswer(this::noRestrictions);
        when(parameters.maxRetriesOrNull(any())).thenAnswer(invocation -> {
            observe(PARAMETERS);
            return null;
        });
        when(aiPolicy.isAiEnabled(any())).thenAnswer(invocation -> {
            observe(AI_POLICY);
            return true;
        });
        when(inventory.fetchLives(any(), any())).thenAnswer(invocation -> {
            observe(LIVES);
            return new StudentLives(cohort, student, 1, 0);
        });
    }

    @AfterEach
    void clearTheDouble() {
        participants.reset();
    }

    private Map<UUID, SectionGroupRestriction> noRestrictions(InvocationOnMock invocation) {
        observe(RESTRICTIONS);
        Collection<UUID> ids = invocation.getArgument(0);
        return ids.stream().collect(Collectors.toMap(Function.identity(), id -> SectionGroupRestriction.NONE));
    }

    private void observe(String origin) {
        reads.add(origin);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            readsInATransaction.add(origin);
        }
    }

    private RoadmapEntity roadmap(boolean archived) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        roadmap.setPrimary(true);
        roadmap.setArchived(archived);
        return roadmaps.save(roadmap);
    }

    private SectionEntity unit(RoadmapEntity roadmap, boolean visible, SectionEntity parent) {
        SectionEntity section = new SectionEntity();
        section.setRoadmap(roadmap);
        section.setName("Unidad");
        section.setCourseSectionId(parent == null ? UUID.randomUUID() : courseSection);
        section.setVisible(visible);
        section.setParentSection(parent);
        return sections.save(section);
    }

    private NodeEntity challengeIn(SectionEntity section) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setName("Desafío");
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setChallengeId(UUID.randomUUID());
        return nodes.save(node);
    }

    private NodeEntity challenge() {
        RoadmapEntity roadmap = roadmap(false);
        SectionEntity section = unit(roadmap, true, null);
        section.setCourseSectionId(courseSection);
        return challengeIn(sections.save(section));
    }

    private void enrollTheStudent() {
        participants.setValidatedStudents(cohort, Set.of(student));
    }

    private ApiException rejection(UUID courseCohortId, NodeEntity node) {
        return assertThrows(ApiException.class, () -> gate.evaluate(courseCohortId, node.getId(), student));
    }

    @Test
    @DisplayName("un intento habilitado consulta todos los orígenes sin una transacción abierta")
    void anEligibleAttemptReadsEverySourceOutsideATransaction() {
        NodeEntity node = challenge();
        enrollTheStudent();

        GateEvaluation evaluation = gate.evaluate(cohort, node.getId(), student);

        assertThat(evaluation.eligible()).isTrue();
        assertThat(evaluation.aiAllowed()).isTrue();
        assertThat(evaluation.courseSectionId()).isEqualTo(courseSection);
        assertThat(reads).contains(PARTICIPANTS, PARAMETERS, AI_POLICY, RESTRICTIONS, LIVES);
        assertThat(readsInATransaction).isEmpty();
    }

    @Test
    @DisplayName("Accounting caído sigue siendo origin_unavailable sin una transacción abierta")
    void anAccountingOutageStaysOriginUnavailable() {
        NodeEntity node = challenge();
        enrollTheStudent();
        when(inventory.fetchLives(any(), any())).thenAnswer(invocation -> {
            observe(LIVES);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "accounting.unavailable");
        });

        GateEvaluation evaluation = gate.evaluate(cohort, node.getId(), student);

        assertThat(evaluation.eligible()).isFalse();
        assertThat(evaluation.reason()).isEqualTo(GateReason.ORIGIN_UNAVAILABLE);
        assertThat(readsInATransaction).isEmpty();
    }

    @Test
    @DisplayName("una zona dentro de una unidad visible se evalúa sin una transacción abierta")
    void aZoneOfAVisibleUnitIsEvaluated() {
        RoadmapEntity roadmap = roadmap(false);
        NodeEntity node = challengeIn(unit(roadmap, true, unit(roadmap, true, null)));
        enrollTheStudent();

        assertThat(gate.evaluate(cohort, node.getId(), student).eligible()).isTrue();
        assertThat(readsInATransaction).isEmpty();
    }

    @Test
    @DisplayName("una zona dentro de una unidad oculta da 404 antes de las restricciones")
    void aZoneOfAHiddenUnitIsNotFound() {
        RoadmapEntity roadmap = roadmap(false);
        NodeEntity node = challengeIn(unit(roadmap, true, unit(roadmap, false, null)));
        enrollTheStudent();

        assertThat(rejection(cohort, node).getStatusCode().value()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(reads).doesNotContain(RESTRICTIONS, LIVES);
    }

    @Test
    @DisplayName("un nodo de otra cohorte da 404 sin consultar ningún origen")
    void aNodeOfAnotherCohortReadsNoSource() {
        NodeEntity node = challenge();

        assertThat(rejection(UUID.randomUUID(), node).getStatusCode().value())
                .isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(reads).isEmpty();
    }

    @Test
    @DisplayName("un nodo inexistente da 404 sin consultar ningún origen")
    void aMissingNodeReadsNoSource() {
        ApiException notFound = assertThrows(ApiException.class,
                () -> gate.evaluate(cohort, UUID.randomUUID(), student));

        assertThat(notFound.getStatusCode().value()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(reads).isEmpty();
    }

    @Test
    @DisplayName("un alumno sin matrícula no llega a las restricciones ni a las vidas")
    void anUnenrolledStudentStopsAfterTheEnrollment() {
        NodeEntity node = challenge();

        GateEvaluation evaluation = gate.evaluate(cohort, node.getId(), student);

        assertThat(evaluation.reason()).isEqualTo(GateReason.NOT_ENROLLED);
        assertThat(reads).contains(PARTICIPANTS).doesNotContain(RESTRICTIONS, LIVES);
        assertThat(readsInATransaction).isEmpty();
    }

    @Test
    @DisplayName("con el curso archivado no se consulta matrícula, restricciones ni vidas en Courses")
    void anArchivedCourseStaysLocal() {
        NodeEntity node = challengeIn(unit(roadmap(true), true, null));

        GateEvaluation evaluation = gate.evaluate(cohort, node.getId(), student);

        assertThat(evaluation.reason()).isEqualTo(GateReason.COURSE_ARCHIVED);
        assertThat(reads).doesNotContain(PARTICIPANTS, RESTRICTIONS, LIVES);
    }
}
