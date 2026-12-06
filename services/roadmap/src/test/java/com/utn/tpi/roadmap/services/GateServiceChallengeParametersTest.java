package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import com.utn.tpi.roadmap.repositories.StudentNodeExceptionRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU-41, T-41.2: el gate adjunta los parámetros efectivos en todas sus salidas
 * (habilitado, desafío dado de baja y origen caído) sin cambiar la decisión.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GateServiceChallengeParametersTest {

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
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(course);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Nodo");
        node.setLivesPolicy(LivesPolicy.STANDARD);
        node.setChallengeId(UUID.randomUUID());
        when(courseParameters.maxRetriesOrNull(course)).thenReturn(null);
        when(nodes.findById(node.getId())).thenReturn(Optional.of(node));
        when(enrollmentResolver.ensureEnrolled(course, student)).thenReturn(true);
        when(groupAccess.accessIncludingDates(any(), any(), any(), any())).thenReturn(UnitAccess.ALLOWED);
    }

    @Test
    @DisplayName("habilitado: adjunta los parámetros sin cambiar la decisión")
    void evaluate_should_attachParameters_when_allowed() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertTrue(result.eligible());
        assertEquals(new ChallengeParameters(null, null, null, false), result.customParameters());
    }

    @Test
    @DisplayName("#377: al alumno, un nodo de desafío le informa su modalidad sin consultar al Motor")
    void evaluateForStudent_should_reportChallengeType_when_nodeIsAChallenge() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluateForStudent(course, node.getId(), student);

        assertEquals(ChallengeType.PRACTICAL, result.challengeType());
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("#377: al alumno, un examen le informa la modalidad de su desafío en el Motor")
    void evaluateForStudent_should_reportTheExamChallengeType_fromTheMotor() {
        node.setType(NodeType.EXAM);
        when(motorCatalog.findChallenge(node.getChallengeId())).thenReturn(Optional.of(new MotorChallengeDetail(
                node.getChallengeId(), "PUBLISHED", NodeType.THEORETICAL_CHALLENGE, null)));
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.EXAM, false, course, true));

        GateEvaluation result = gate.evaluateForStudent(course, node.getId(), student);

        assertTrue(result.eligible());
        assertEquals(ChallengeType.THEORETICAL, result.challengeType());
    }

    @Test
    @DisplayName("#377: con el Motor caído el examen sigue habilitado para el alumno, sin modalidad")
    void evaluateForStudent_should_keepTheDecision_when_theMotorDoesNotAnswerTheExamType() {
        node.setType(NodeType.EXAM);
        when(motorCatalog.findChallenge(node.getChallengeId()))
                .thenThrow(new MotorCatalogUnavailableException(new IllegalStateException("caído")));
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.EXAM, false, course, true));

        GateEvaluation result = gate.evaluateForStudent(course, node.getId(), student);

        assertTrue(result.eligible());
        assertNull(result.challengeType());
    }

    @Test
    @DisplayName("#377: el gate del Motor no informa la modalidad ni vuelve a llamar al Motor")
    void evaluate_should_notReportTheChallengeType_forTheMotor() {
        node.setType(NodeType.EXAM);
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.EXAM, false, course, true));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertTrue(result.eligible());
        assertNull(result.challengeType());
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("#377: un examen apagado responde 403 sin pagar la lectura al Motor")
    void evaluateForStudent_should_notAskTheMotor_when_theNodeIsUnavailable() {
        node.setType(NodeType.EXAM);
        node.setAvailable(false);

        ApiException error = assertThrows(ApiException.class,
                () -> gate.evaluateForStudent(course, node.getId(), student));

        assertEquals(HttpStatus.FORBIDDEN.value(), error.getStatusCode().value());
        verifyNoInteractions(motorCatalog);
    }

    @Test
    @DisplayName("el override del nodo y su política de IA viajan al Motor")
    void evaluate_should_attachNodeOverrides_when_nodeHasThem() {
        node.setAllowedRetries(1);
        node.setTimeLimitMinutes(20);
        node.setUsesAi(true);
        node.setAiRoles("TUTOR");
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertEquals(new ChallengeParameters(1, 20, null, false, null, true,
                List.of("TUTOR"), null), result.customParameters());
    }

    @Test
    @DisplayName("PAR-13: sin override del nodo, los reintentos viajan null y Motor aplica el tope")
    void evaluate_should_sendNullRetries_whenNodeHasNoOverride() {
        when(courseParameters.maxRetriesOrNull(course)).thenReturn(2);
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        // Mandar el techo como valor del nodo reemplazaría al desafío: Motor lo aplica aparte.
        assertEquals(new ChallengeParameters(null, null, null, false), result.customParameters());
    }

    @Test
    @DisplayName("PAR-13: el tope de la cohorte acota el override de reintentos del nodo")
    void evaluate_should_capRetries_whenNodeSetsMoreThanPar13() {
        node.setAllowedRetries(5);
        when(courseParameters.maxRetriesOrNull(course)).thenReturn(2);
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertEquals(new ChallengeParameters(2, null, null, false), result.customParameters());
    }

    @Test
    @DisplayName("desafío dado de baja: el bloqueo también viaja con los parámetros")
    void evaluate_should_attachParameters_when_challengeUnavailable() {
        node.setChallengeUnavailable(true);
        UUID sectionId = UUID.randomUUID();
        node.getSection().setCourseSectionId(sectionId);

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertFalse(result.eligible());
        assertEquals(GateReason.CHALLENGE_UNAVAILABLE, result.reason());
        assertEquals(new ChallengeParameters(null, null, null, false), result.customParameters());
        // El camino bloqueado conserva la sección de Cursos de la unidad.
        assertEquals(sectionId, result.courseSectionId());
    }

    @Test
    @DisplayName("origen caído: el bloqueo fail-closed también viaja con los parámetros")
    void evaluate_should_attachParameters_when_originUnavailable() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any()))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "origin.down"));
        UUID sectionId = UUID.randomUUID();
        node.getSection().setCourseSectionId(sectionId);

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertFalse(result.eligible());
        assertEquals(GateReason.ORIGIN_UNAVAILABLE, result.reason());
        assertEquals(new ChallengeParameters(null, null, null, false), result.customParameters());
        assertEquals(sectionId, result.courseSectionId());
    }

    @Test
    @DisplayName("nodo examen: is_exam viaja true en los parámetros del gate")
    void evaluate_should_reportExamParameter_when_nodeIsExam() {
        node.setType(NodeType.EXAM);
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, true));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertEquals(new ChallengeParameters(null, null, null, true), result.customParameters());
    }

    @Test
    @DisplayName("excepción del alumno: sus intentos reemplazan a los del nodo en custom_parameters")
    void evaluate_should_useStudentRetries_when_exceptionHasRetries() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));
        Instant until = Instant.parse("2026-11-20T23:59:59Z");
        when(exceptions.findByNodeIdAndStudentId(node.getId(), student)).thenReturn(Optional.of(
                StudentNodeExceptionEntity.builder().availableUntil(until).allowedRetries(5).build()));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertEquals(5, result.customParameters().allowedRetries());
        assertEquals(new StudentException(until, 5), result.studentException());
        assertEquals(until, result.effectiveUntil());
    }

    @Test
    @DisplayName("excepción sin reintentos: custom_parameters conserva los del nodo")
    void evaluate_should_keepNodeRetries_when_exceptionHasNoRetries() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));
        when(exceptions.findByNodeIdAndStudentId(node.getId(), student)).thenReturn(Optional.of(
                StudentNodeExceptionEntity.builder().availableUntil(Instant.parse("2026-11-20T23:59:59Z")).build()));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertNull(result.customParameters().allowedRetries());
        assertEquals(new StudentException(Instant.parse("2026-11-20T23:59:59Z"), null), result.studentException());
    }

    @Test
    @DisplayName("sin excepción: student_exception y effective_until salen null y los intentos no cambian")
    void evaluate_should_leaveWindowNull_when_noException() {
        when(evaluator.conclude(any(NodeEntity.class), any(), any())).thenReturn(
                GateEvaluation.allowed(node.getChallengeId(), AttemptType.NORMAL, false, course, false));

        GateEvaluation result = gate.evaluate(course, node.getId(), student);

        assertNull(result.studentException());
        assertNull(result.effectiveUntil());
        assertNull(result.customParameters().allowedRetries());
    }
}
