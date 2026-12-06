package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.AiPolicy;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * El pre-chequeo del alumno ({@code GET /courses/{id}/nodes/{nodeId}/eligibility})
 * no describe nodos de una cohorte ajena: a quien no está matriculado le responde
 * solo el motivo, sin el desafío, sus parámetros, la política de IA ni la sección.
 * El gate del Motor no cambia: sigue devolviendo el detalle completo.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GateServiceStudentOutsiderTest {

    @Mock
    private NodeRepository nodes;

    @Mock
    private GateEvaluator evaluator;

    @Mock
    private InventoryClient inventory;

    @Mock
    private GroupAccessService groupAccess;

    @Mock
    private EnrollmentResolver enrollmentResolver;

    @Mock
    private CourseAiPolicyClient courseAiPolicy;

    @Mock
    private EffectiveCourseParameterService courseParameters;

    @Mock
    private MotorCatalogClient motorCatalog;

    @Mock
    private FreeAttemptResolver freeAttempts;

    @Mock
    private StudentNodeExceptionRepository exceptions;

    private GateService gate;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private RoadmapEntity roadmap;

    private NodeEntity node;

    @BeforeEach
    void setUp() {
        gate = new GateService(nodes, evaluator, inventory, groupAccess, enrollmentResolver,
                new ChallengeParameterResolver(), courseParameters,
                courseAiPolicy, mock(PlatformTransactionManager.class),
                new RecoveryChallengeResolver(nodes, mock(RecoveryChallengeUseRepository.class),
                        mock(RecoveryChallengeCandidateRepository.class)),
                new ChallengeTypeResolver(motorCatalog), freeAttempts, exceptions,
                mock(NodeAttemptStartRecorder.class),
                mock(ChallengePublicationService.class));
        roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(course);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        section.setCourseSectionId(UUID.randomUUID());
        node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Nodo de otra cohorte");
        node.setLivesPolicy(LivesPolicy.STANDARD);
        node.setChallengeId(UUID.randomUUID());
        node.setMandatory(true);
        when(nodes.findById(node.getId())).thenReturn(Optional.of(node));
        when(exceptions.findByNodeIdAndStudentId(any(), any())).thenReturn(Optional.empty());
    }

    private void notEnrolled() {
        when(enrollmentResolver.ensureEnrolled(course, student)).thenReturn(false);
    }

    /**
     * Lo único que recibe el alumno ajeno: el motivo, la cohorte y la forma del intento.
     * @param expected motivo esperado
     * @param answer respuesta del gate
     */
    private void assertOnlyTheReason(GateReason expected, GateEvaluation answer) {
        assertFalse(answer.eligible());
        assertEquals(expected, answer.reason());
        assertEquals(course, answer.courseCohortId());
        assertEquals(AttemptType.NORMAL, answer.attemptType());
        assertNull(answer.challengeId());
        assertNull(answer.customParameters());
        assertFalse(answer.aiAllowed());
        assertEquals(AiPolicy.NONE, answer.aiPolicy());
        assertNull(answer.aiRoles());
        assertNull(answer.courseSectionId());
        assertNull(answer.challengeType());
        assertNull(answer.studentException());
        assertNull(answer.effectiveUntil());
    }

    @Nested
    @DisplayName("alumno que no está en la cohorte")
    class Outsider {

        @Test
        @DisplayName("un nodo común responde not_enrolled sin datos del nodo y sin consultar a Courses ni al Motor")
        void aRegularNodeAnswersOnlyTheReason() {
            notEnrolled();

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertOnlyTheReason(GateReason.NOT_ENROLLED, answer);
            verifyNoInteractions(courseAiPolicy, motorCatalog, inventory, evaluator, freeAttempts);
        }

        @Test
        @DisplayName("un desafío dado de baja no revela challenge_unavailable ni su id")
        void anArchivedChallengeIsNotDisclosed() {
            node.setChallengeUnavailable(true);
            notEnrolled();

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertOnlyTheReason(GateReason.NOT_ENROLLED, answer);
        }

        @Test
        @DisplayName("un nodo apagado responde not_enrolled en lugar del 403 que confirma que existe")
        void anUnavailableNodeIsNotConfirmed() {
            node.setAvailable(false);
            notEnrolled();

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertOnlyTheReason(GateReason.NOT_ENROLLED, answer);
        }

        @Test
        @DisplayName("con el curso archivado gana course_archived y la matrícula se mira solo en local")
        void anArchivedCourseKeepsItsReasonAndOnlyChecksLocally() {
            roadmap.setArchived(true);
            when(enrollmentResolver.isLocallyEnrolled(course, student)).thenReturn(false);

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertOnlyTheReason(GateReason.COURSE_ARCHIVED, answer);
            verify(enrollmentResolver, never()).ensureEnrolled(any(), any());
        }

        @Test
        @DisplayName("si Courses no confirma la matrícula responde origin_unavailable, también sin datos del nodo")
        void coursesDownAnswersOriginUnavailable() {
            when(enrollmentResolver.ensureEnrolled(course, student))
                    .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "courses.unavailable"));

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertOnlyTheReason(GateReason.ORIGIN_UNAVAILABLE, answer);
        }

        @Test
        @DisplayName("un error de Courses que no es de disponibilidad sigue su camino")
        void otherCoursesErrorsPropagate() {
            ApiException rejected = new ApiException(HttpStatus.BAD_GATEWAY, "courses.rejected");
            when(enrollmentResolver.ensureEnrolled(course, student)).thenThrow(rejected);

            ApiException thrown = assertThrows(ApiException.class,
                    () -> gate.evaluateForStudent(course, node.getId(), student));

            assertSame(rejected, thrown);
        }
    }

    @Nested
    @DisplayName("lo que no cambia")
    class Unchanged {

        @Test
        @DisplayName("el alumno matriculado sigue viendo challenge_unavailable con el desafío")
        void anEnrolledStudentStillSeesTheArchivedChallenge() {
            node.setChallengeUnavailable(true);
            when(enrollmentResolver.ensureEnrolled(course, student)).thenReturn(true);

            GateEvaluation answer = gate.evaluateForStudent(course, node.getId(), student);

            assertEquals(GateReason.CHALLENGE_UNAVAILABLE, answer.reason());
            assertEquals(node.getChallengeId(), answer.challengeId());
            assertEquals(node.getSection().getCourseSectionId(), answer.courseSectionId());
        }

        @Test
        @DisplayName("el gate del Motor no adelanta la matrícula: un desafío dado de baja trae su detalle")
        void theMotorGateKeepsItsOrder() {
            node.setChallengeUnavailable(true);
            notEnrolled();

            GateEvaluation answer = gate.evaluateForMotor(course, node.getId(), student, false);

            assertEquals(GateReason.CHALLENGE_UNAVAILABLE, answer.reason());
            assertEquals(node.getChallengeId(), answer.challengeId());
            verify(enrollmentResolver, never()).ensureEnrolled(any(), any());
        }
    }
}
