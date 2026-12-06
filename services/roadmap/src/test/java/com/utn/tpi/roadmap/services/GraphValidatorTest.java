package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de validación de asignación de desafíos en el editor (#201, #212).
 */
@ExtendWith(MockitoExtension.class)
class GraphValidatorTest {

    @Mock
    private SectionRepository sections;

    @Mock
    private NodeRepository nodes;

    @Mock
    private MotorCatalogClient motorCatalog;

    @Mock
    private CoursesMaterialClient coursesMaterial;

    @Mock
    private CourseRestrictionsClient restrictions;

    @Mock
    private PrerequisiteGraphService graph;

    @Mock
    private NodePrerequisiteRepository prerequisites;

    @Mock
    private GraphNodeProperties nodeProperties;

    @Mock
    private EffectiveCourseParameterService courseParameters;

    @Mock
    private com.utn.tpi.roadmap.clients.courses.CourseCohortsClient courseCohorts;

    private GraphValidator validator;

    private final UUID professorId = UUID.randomUUID();
    private final UUID otherProfessorId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        validator = new GraphValidator(
                sections,
                nodes,
                motorCatalog,
                coursesMaterial,
                restrictions,
                graph,
                prerequisites,
                nodeProperties,
                courseParameters,
                courseCohorts,
                new LegacyRolePlatformAccess()
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(String role, UUID userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        userId,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + role))
                )
        );
    }

    @Test
    void gestorNotAssignedToTheCohortCannotAssignAnotherAuthorsChallenge() {
        authenticate(Roles.GESTOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));
        when(motorCatalog.fetchPublishedChallenges(cohortId)).thenReturn(List.of(new MotorChallenge(
                challengeId, NodeType.PRACTICAL_CHALLENGE, "Punteros", "MEDIUM", otherProfessorId, cohortId)));
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(Set.of());

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void gestorAssignedToTheCohortAssignsAnotherAuthorsChallenge() {
        authenticate(Roles.GESTOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));
        when(motorCatalog.fetchPublishedChallenges(cohortId)).thenReturn(List.of(new MotorChallenge(
                challengeId, NodeType.PRACTICAL_CHALLENGE, "Punteros", "MEDIUM", otherProfessorId, cohortId)));
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(Set.of(cohortId));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
    }

    @Test
    void adminAssignsAnyPublishedChallengeWithoutAskingForTheCohort() {
        authenticate(Roles.ADMIN, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        verify(motorCatalog, never()).fetchPublishedChallenges(cohortId);
    }

    @Test
    void returnsMotorDetailSoCallerCanDetectDraftWithoutSecondCall() {
        authenticate(Roles.GESTOR, professorId);
        MotorChallengeDetail detail = new MotorChallengeDetail(
                challengeId, "DRAFT", NodeType.PRACTICAL_CHALLENGE, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(detail));

        MotorChallengeDetail result = validator.requireKnownChallenge(
                null, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId);

        assertEquals(detail, result);
        org.junit.jupiter.api.Assertions.assertTrue(result.isDraft());
    }

    @Test
    void contentNodeWithoutChallengeReturnsNoDetail() {
        org.junit.jupiter.api.Assertions.assertNull(validator.requireKnownChallenge(
                null, NodeType.CONTENT, null, professorId));
    }

    @Test
    void adminAssignsPublishedChallengeOfAnotherAuthorWithoutForbidden() {
        authenticate(Roles.ADMIN, professorId);
        MotorChallengeDetail detail = new MotorChallengeDetail(
                challengeId,
                "PUBLISHED",
                NodeType.PRACTICAL_CHALLENGE,
                otherProfessorId
        );
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(detail));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId,
                NodeType.PRACTICAL_CHALLENGE,
                challengeId,
                professorId
        ));
    }

    @Test
    void professorAssigningAnotherAuthorChallengeThrowsForbidden() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        MotorChallengeDetail detail = new MotorChallengeDetail(
                challengeId,
                "PUBLISHED",
                NodeType.PRACTICAL_CHALLENGE,
                otherProfessorId
        );
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(detail));

        ApiException exception = assertThrows(
                ApiException.class,
                () -> validator.requireKnownChallenge(
                        nodeId,
                        NodeType.PRACTICAL_CHALLENGE,
                        challengeId,
                        professorId
                )
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("error.node.challenge-not-owner", exception.getDetailMessageCode());
    }

    @Test
    void professorCanReuseAnotherAuthorsChallengeOnlyThroughValidatedClonePath() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));

        assertDoesNotThrow(() -> validator.requireKnownChallengeForClone(
                null, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                null, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void professorAssigningOwnChallengeSucceeds() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        MotorChallengeDetail detail = new MotorChallengeDetail(
                challengeId,
                "PUBLISHED",
                NodeType.PRACTICAL_CHALLENGE,
                professorId
        );
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(detail));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId,
                NodeType.PRACTICAL_CHALLENGE,
                challengeId,
                professorId
        ));
    }

    @Test
    void professorCannotAssignAPublishedChallengeOfAnotherTeacherOfTheCohort() {
        // Cada docente arma su roadmap con sus propios desafíos, igual que el pool del editor.
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("error.node.challenge-not-owner", exception.getDetailMessageCode());
    }

    @Test
    void professorCannotAssignAChallengeWhoseAuthorDoesNotTeachTheCohort() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("error.node.challenge-not-owner", exception.getDetailMessageCode());
    }

    @Test
    void professorAssignsAnotherAuthorsPoolChallengeOfTheSameAssignedCohort() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));
        when(motorCatalog.fetchPublishedChallenges(cohortId)).thenReturn(List.of(new MotorChallenge(
                challengeId, NodeType.PRACTICAL_CHALLENGE, "Punteros", "MEDIUM", otherProfessorId, cohortId)));
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(Set.of(cohortId));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
    }

    @Test
    void professorCannotAssignAPoolChallengeOfACohortHeIsNotAssignedTo() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));
        when(motorCatalog.fetchPublishedChallenges(cohortId)).thenReturn(List.of(new MotorChallenge(
                challengeId, NodeType.PRACTICAL_CHALLENGE, "Punteros", "MEDIUM", otherProfessorId, cohortId)));
        when(courseCohorts.activeCohortIds(professorId)).thenReturn(Set.of(UUID.randomUUID()));

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void professorCannotAssignAPoolChallengeOfAnotherCohortEvenIfAssignedToBoth() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));
        when(motorCatalog.fetchPublishedChallenges(cohortId)).thenReturn(List.of());

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
    }

    @Test
    void theAuthorOfAChallengeIsReadFromTheListingWhenTheDetailOmitsIt() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, null)));
        when(motorCatalog.fetchPublishedChallenges()).thenReturn(List.of(new MotorChallenge(
                challengeId, NodeType.PRACTICAL_CHALLENGE, "Punteros", "MEDIUM", professorId)));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
    }

    @Test
    void theOwnerAssignsHisOwnDraftWhoseAuthorComesOnlyInTheDetail() {
        // El catálogo por id trae author_id: un borrador se resuelve sin tocar el listado,
        // que nunca devuelve borradores.
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "DRAFT", NodeType.PRACTICAL_CHALLENGE, professorId)));

        assertDoesNotThrow(() -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));
        verify(motorCatalog, never()).fetchDraftChallenges();
    }

    @Test
    void aProfessorOutsideTheCohortCannotAssignSomeoneElsesDraftFromTheDetail() {
        authenticate(Roles.COURSE_PROFESSOR, professorId);
        when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(new MotorChallengeDetail(
                challengeId, "DRAFT", NodeType.PRACTICAL_CHALLENGE, otherProfessorId)));

        ApiException exception = assertThrows(ApiException.class, () -> validator.requireKnownChallenge(
                nodeId, NodeType.PRACTICAL_CHALLENGE, challengeId, professorId, cohortId));

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        assertEquals("error.node.challenge-not-owner", exception.getDetailMessageCode());
        verify(motorCatalog, never()).fetchDraftChallenges();
    }

    @Test
    void retriesAtTheConfiguredCapAreAccepted() {
        when(courseParameters.maxRetries(cohortId)).thenReturn(5);

        assertDoesNotThrow(() -> validator.requireRetriesFit(nodeId, cohortId, 5));
    }

    @Test
    void retriesAboveTheConfiguredCapAreRejected() {
        when(courseParameters.maxRetries(cohortId)).thenReturn(5);

        ApiException exception = assertThrows(ApiException.class,
                () -> validator.requireRetriesFit(nodeId, cohortId, 6));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("error.node.retries-out-of-range", exception.getDetailMessageCode());
    }

    @Test
    void withoutConfiguredCapOnlyTheMinimumApplies() {
        when(courseParameters.maxRetries(cohortId)).thenReturn(null);
        when(nodeProperties.maxRetries()).thenReturn(null);

        assertDoesNotThrow(() -> validator.requireRetriesFit(nodeId, cohortId, Integer.MAX_VALUE));
    }

    @Test
    void aCustomDifficultyMissingFromTheCatalogIsRejected() {
        when(courseParameters.isDifficultyCatalogAvailable(cohortId)).thenReturn(true);
        when(courseParameters.hasDifficulty(cohortId, "very_hard")).thenReturn(false);

        ApiException exception = assertThrows(ApiException.class,
                () -> validator.requireDifficultyFits(nodeId, cohortId, "very_hard"));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("error.node.difficulty-unknown", exception.getDetailMessageCode());
    }

    @Test
    void aCustomDifficultyWithTheCatalogDownIsServiceUnavailable() {
        when(courseParameters.isDifficultyCatalogAvailable(cohortId)).thenReturn(false);

        ApiException exception = assertThrows(ApiException.class,
                () -> validator.requireDifficultyFits(nodeId, cohortId, "very_hard"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals("error.courses.parameters-unavailable", exception.getDetailMessageCode());
    }

    @Test
    void takingTheLastRecoveryNodeOutOfRecoveryIsRejected() {
        RoadmapEntity roadmap = roadmap();
        NodeEntity recovery = node(roadmap, LivesPolicy.RECOVERY);

        ApiException exception = assertThrows(ApiException.class, () -> validator
                .requireRecoveryNodeKeptOnUpdate(roadmap, recovery.getId(), LivesPolicy.RECOVERY, LivesPolicy.LLM));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("roadmap.recovery-node-required", exception.getMessageKey());
    }

    @Test
    void changingTheOnlyRecoveryNodeIntoAnotherTypeIsRejected() {
        RoadmapEntity roadmap = roadmap();
        NodeEntity recovery = node(roadmap, LivesPolicy.RECOVERY);

        ApiException exception = assertThrows(ApiException.class, () -> validator
                .requireRecoveryNodeKeptOnUpdate(roadmap, recovery.getId(), LivesPolicy.RECOVERY, LivesPolicy.STANDARD));

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals("roadmap.recovery-node-required", exception.getMessageKey());
    }

    @Test
    void anotherRecoveryNodeLetsTheFirstOneChangePolicy() {
        RoadmapEntity roadmap = roadmap();
        NodeEntity recovery = node(roadmap, LivesPolicy.RECOVERY);
        node(roadmap, LivesPolicy.RECOVERY);
        when(nodes.countRecoveryNodesExcludingIds(any(), any())).thenReturn(1L);

        assertDoesNotThrow(() -> validator
                .requireRecoveryNodeKeptOnUpdate(roadmap, recovery.getId(), LivesPolicy.RECOVERY, LivesPolicy.STANDARD));
    }

    @Test
    void keepingANodeInRecoveryOrChangingAnotherOneIsAlwaysAllowed() {
        RoadmapEntity roadmap = roadmap();
        NodeEntity recovery = node(roadmap, LivesPolicy.RECOVERY);
        NodeEntity standard = node(roadmap, LivesPolicy.STANDARD);

        assertDoesNotThrow(() -> validator
                .requireRecoveryNodeKeptOnUpdate(roadmap, recovery.getId(), LivesPolicy.RECOVERY, LivesPolicy.RECOVERY));
        assertDoesNotThrow(() -> validator
                .requireRecoveryNodeKeptOnUpdate(roadmap, standard.getId(), LivesPolicy.STANDARD, LivesPolicy.LLM));
    }

    private static RoadmapEntity roadmap() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(UUID.randomUUID());
        roadmap.setName("Roadmap principal");
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        roadmap.getSections().add(section);
        return roadmap;
    }

    private static NodeEntity node(RoadmapEntity roadmap, LivesPolicy livesPolicy) {
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setName("Nodo");
        node.setLivesPolicy(livesPolicy);
        SectionEntity section = roadmap.getSections().get(0);
        node.setSection(section);
        section.getNodes().add(node);
        return node;
    }
}
