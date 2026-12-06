package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Alta automática del job y publicación del pool de recuperación. */
@ExtendWith(MockitoExtension.class)
class RecoveryProvisioningServiceTest {

    @Mock
    private NodeRepository nodes;

    @Mock
    private SectionRepository sections;

    @Mock
    private RecoveryGenerationJobRepository jobs;

    @Mock
    private RecoveryChallengeCandidateRepository candidates;

    @Mock
    private MotorCatalogClient motorCatalog;

    @Mock
    private CourseAiPolicyClient aiPolicy;

    @Mock
    private RecoveryStreamService stream;

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private RecoveryProvisionPending pending;

    private RecoveryProvisioningService service;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID roadmapId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-11-16T12:00:00Z");

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        RecoveryProperties properties = new RecoveryProperties(true, true, true, 3,
                List.of(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(5)));
        service = new RecoveryProvisioningService(nodes, sections, jobs, candidates, motorCatalog,
                aiPolicy, properties, clock, stream, roadmaps, pending);
    }

    @Test
    @DisplayName("handleStartable corre en su propia transacción, después del commit del nodo")
    void handleStartable_shouldRunInItsOwnTransaction() throws NoSuchMethodException {
        var method = RecoveryProvisioningService.class.getMethod(
                "handleStartable", ChallengeStartable.class);
        var transactional = method.getAnnotation(Transactional.class);

        assertNotNull(transactional);
        assertEquals(Propagation.REQUIRES_NEW, transactional.propagation());
    }

    @Test
    @DisplayName("con IA crea un job teórico en cola y no crea el nodo")
    void handleStartable_shouldQueueJob_whenAiIsEnabled() {
        SectionEntity section = section();
        when(sections.findById(sectionId)).thenReturn(Optional.of(section));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L);
        when(jobs.existsBySectionIdAndActiveSlotIsNotNull(sectionId)).thenReturn(false);
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(true);
        when(jobs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.handleStartable(event());

        ArgumentCaptor<RecoveryGenerationJobEntity> captor =
                ArgumentCaptor.forClass(RecoveryGenerationJobEntity.class);
        verify(jobs).save(captor.capture());
        assertEquals(RecoveryJobStatus.QUEUED, captor.getValue().getStatus());
        assertEquals(RecoveryModality.THEORETICAL, captor.getValue().getModality());
        assertEquals(sectionId, captor.getValue().getActiveSlot());
        verify(nodes, never()).save(any());
    }

    @Test
    @DisplayName("sin IA reutiliza el desafío y crea el nodo de recuperación")
    void handleStartable_shouldCreateRecoveryNode_whenAiIsDisabled() {
        SectionEntity section = section();
        when(sections.findById(sectionId)).thenReturn(Optional.of(section));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L);
        when(jobs.existsBySectionIdAndActiveSlotIsNotNull(sectionId)).thenReturn(false);
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(false);
        when(nodes.existsBySectionAndNameIgnoreCase(section, RecoveryProvisioningService.RECOVERY_NODE_NAME))
                .thenReturn(false);
        when(nodes.maxSortOrderInSection(sectionId)).thenReturn(4);
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.handleStartable(event());

        ArgumentCaptor<NodeEntity> captor = ArgumentCaptor.forClass(NodeEntity.class);
        verify(nodes).save(captor.capture());
        NodeEntity recovery = captor.getValue();
        assertEquals(RecoveryProvisioningService.RECOVERY_NODE_NAME, recovery.getName());
        assertEquals(LivesPolicy.RECOVERY, recovery.getLivesPolicy());
        assertEquals(challengeId, recovery.getChallengeId());
        assertEquals(5, recovery.getSortOrder());
        verify(jobs, never()).save(any());
    }

    @Test
    @DisplayName("si la sección ya tiene recuperación no crea nada")
    void handleStartable_shouldDoNothing_whenRecoveryAlreadyExists() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        service.handleStartable(event());

        verify(jobs, never()).save(any());
        verify(nodes, never()).save(any());
        verify(aiPolicy, never()).isAiEnabled(any());
    }

    @Test
    @DisplayName("si la sección tuvo una recuperación borrada no la vuelve a crear")
    void handleStartable_shouldNotRespawn_whenARecoveryNodeWasDeleted() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L);
        when(nodes.countDeletedRecoveryNodesInSection(sectionId)).thenReturn(1L);

        service.handleStartable(event());

        verify(jobs, never()).save(any());
        verify(nodes, never()).save(any());
        verify(aiPolicy, never()).isAiEnabled(any());
    }

    @Test
    @DisplayName("con IA pedida pero sin calibrar (ai_enabled=false) crea el nodo con un desafío de la sección")
    void handleStartable_shouldProvisionWithoutAi_whenAiIsRequestedButNotCalibrated() {
        SectionEntity section = section();
        NodeEntity challengeNode = new NodeEntity();
        challengeNode.setType(NodeType.PRACTICAL_CHALLENGE);
        challengeNode.setChallengeId(challengeId);
        challengeNode.setAvailable(true);
        challengeNode.setChallengePublished(true);
        when(sections.findById(sectionId)).thenReturn(Optional.of(section));
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(false);
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(challengeNode));
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.handleStartable(new ChallengeStartable(courseCohortId, roadmapId, sectionId, null, null,
                RecoveryModality.PRACTICAL));

        ArgumentCaptor<NodeEntity> captor = ArgumentCaptor.forClass(NodeEntity.class);
        verify(nodes).save(captor.capture());
        assertEquals(LivesPolicy.RECOVERY, captor.getValue().getLivesPolicy());
        assertEquals(challengeId, captor.getValue().getChallengeId());
    }

    @Test
    @DisplayName("un desafío agregado después a la sección entra a la rotación del pool")
    void pool_shouldListAChallengeAddedLaterToTheSection() {
        UUID later = UUID.randomUUID();
        NodeEntity recovery = new NodeEntity();
        ReflectionTestUtils.setField(recovery, "id", nodeId);
        recovery.setType(NodeType.PRACTICAL_CHALLENGE);
        recovery.setChallengeId(challengeId);
        NodeEntity added = new NodeEntity();
        ReflectionTestUtils.setField(added, "id", UUID.randomUUID());
        added.setType(NodeType.PRACTICAL_CHALLENGE);
        added.setName("Nuevo");
        added.setChallengeId(later);
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.findRecoveryNodesBySectionId(sectionId)).thenReturn(List.of(recovery));
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(recovery, added));

        com.utn.tpi.roadmap.dtos.RecoveryDtos.PoolView view = service.pool(sectionId);

        assertEquals(List.of(challengeId, later),
                view.rotation().stream().map(com.utn.tpi.roadmap.dtos.RecoveryDtos.RotationItem::challengeId).toList());
    }

    @Test
    @DisplayName("el desafío activo del pool conserva el nombre del nodo de la sección que lo usa")
    void pool_shouldNameTheActiveChallengeAfterTheSectionNodeThatUsesIt() {
        NodeEntity recovery = new NodeEntity();
        ReflectionTestUtils.setField(recovery, "id", nodeId);
        recovery.setType(NodeType.THEORETICAL_CHALLENGE);
        recovery.setName("Recuperación de vida");
        recovery.setChallengeId(challengeId);
        NodeEntity source = new NodeEntity();
        ReflectionTestUtils.setField(source, "id", UUID.randomUUID());
        source.setType(NodeType.THEORETICAL_CHALLENGE);
        source.setName("Conceptos básicos");
        source.setChallengeId(challengeId);
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.findRecoveryNodesBySectionId(sectionId)).thenReturn(List.of(recovery));
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(source));

        com.utn.tpi.roadmap.dtos.RecoveryDtos.PoolView view = service.pool(sectionId);

        assertEquals(1, view.rotation().size());
        assertEquals("Conceptos básicos", view.rotation().get(0).title());
        assertEquals("ACTIVE", view.rotation().get(0).status());
    }

    @Test
    @DisplayName("publicar sin nodo previo crea el ancla y suma el candidato")
    void publish_shouldCreateNodeAndCandidate_whenSectionHasNoRecovery() {
        RecoveryGenerationJobEntity job = job();
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> {
            RecoveryChallengeCandidateEntity saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            return saved;
        });
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L);
        when(nodes.existsBySectionAndNameIgnoreCase(any(), any())).thenReturn(false);
        when(nodes.maxSortOrderInSection(sectionId)).thenReturn(2);
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        RecoveryProvisioningService.PublishOutcome outcome =
                service.publish(job, challengeId, "Recuperación", UUID.randomUUID());

        assertEquals(true, outcome.nodeCreated());
        ArgumentCaptor<NodeEntity> nodeCaptor = ArgumentCaptor.forClass(NodeEntity.class);
        verify(nodes).save(nodeCaptor.capture());
        assertEquals(challengeId, nodeCaptor.getValue().getChallengeId());
        ArgumentCaptor<RecoveryChallengeCandidateEntity> candidateCaptor =
                ArgumentCaptor.forClass(RecoveryChallengeCandidateEntity.class);
        verify(candidates).save(candidateCaptor.capture());
        assertEquals(RecoveryCandidateStatus.PUBLISHED, candidateCaptor.getValue().getStatus());
        assertNotNull(outcome.candidateId());
    }

    @Test
    @DisplayName("publicar con nodo existente no reemplaza el ancla")
    void publish_shouldOnlyAddCandidate_whenSectionAlreadyHasRecovery() {
        RecoveryGenerationJobEntity job = job();
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        RecoveryProvisioningService.PublishOutcome outcome =
                service.publish(job, challengeId, null, UUID.randomUUID());

        assertEquals(false, outcome.nodeCreated());
        verify(nodes, never()).save(any());
    }

    @Test
    @DisplayName("publicar bloquea el roadmap antes de contar los nodos de recuperación")
    void publish_shouldLockRoadmapBeforeCountingRecoveryNodes() {
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        service.publish(job(), challengeId, null, UUID.randomUUID());

        InOrder order = inOrder(roadmaps, nodes);
        order.verify(roadmaps).findByIdForUpdate(roadmapId);
        order.verify(nodes).countRecoveryNodesInSection(sectionId);
    }

    @Test
    @DisplayName("publicar ya no consulta al Motor: lo valida antes el llamador, sin transacción")
    void publish_shouldNotCallMotor() {
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        service.publish(job(), challengeId, null, UUID.randomUUID());

        verify(motorCatalog, never()).findChallenge(any());
    }

    @Test
    @DisplayName("handleStartable lee la política de IA antes del lock y recuenta con el roadmap bloqueado")
    void handleStartable_shouldReadAiPolicyBeforeLockingAndRecountUnderTheLock() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        // Libre al mirar sin lock; otro lo provisionó mientras se leía la política.
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L, 1L);
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(true);

        service.handleStartable(event());

        InOrder order = inOrder(aiPolicy, roadmaps, nodes);
        order.verify(nodes).countRecoveryNodesInSection(sectionId);
        order.verify(aiPolicy).isAiEnabled(courseCohortId);
        order.verify(roadmaps).findByIdForUpdate(roadmapId);
        order.verify(nodes).countRecoveryNodesInSection(sectionId);
        verify(jobs, never()).save(any());
    }

    @Test
    @DisplayName("handleStartable no llama a Courses ni bloquea si la sección ya tiene recuperación")
    void handleStartable_shouldSkipCoursesAndLock_whenAlreadyProvisioned() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        service.handleStartable(event());

        verify(aiPolicy, never()).isAiEnabled(any());
        verify(roadmaps, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("un desafío publicado de la misma modalidad se puede publicar")
    void requirePublishable_shouldAcceptPublishedChallengeOfTheJobModality() {
        when(motorCatalog.findChallenge(challengeId))
                .thenReturn(Optional.of(new MotorChallengeDetail(challengeId, "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, UUID.randomUUID())));

        service.requirePublishable(job(), challengeId);

        verify(motorCatalog).findChallenge(challengeId);
    }

    @Test
    @DisplayName("un desafío sin publicar da 409")
    void requirePublishable_shouldRejectDraftChallenge() {
        when(motorCatalog.findChallenge(challengeId))
                .thenReturn(Optional.of(new MotorChallengeDetail(challengeId, "DRAFT",
                        NodeType.PRACTICAL_CHALLENGE, UUID.randomUUID())));

        ApiException rejected = assertThrows(ApiException.class,
                () -> service.requirePublishable(job(), challengeId));

        assertEquals(HttpStatus.CONFLICT, rejected.getStatusCode());
    }

    @Test
    @DisplayName("un desafío de otra modalidad da 400")
    void requirePublishable_shouldRejectOtherModality() {
        when(motorCatalog.findChallenge(challengeId))
                .thenReturn(Optional.of(new MotorChallengeDetail(challengeId, "PUBLISHED",
                        NodeType.THEORETICAL_CHALLENGE, UUID.randomUUID())));

        ApiException rejected = assertThrows(ApiException.class,
                () -> service.requirePublishable(job(), challengeId));

        assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());
    }

    @Test
    @DisplayName("sin desafío da 400 y no llama al Motor")
    void requirePublishable_shouldRejectMissingChallenge() {
        ApiException rejected = assertThrows(ApiException.class,
                () -> service.requirePublishable(job(), null));

        assertEquals(HttpStatus.BAD_REQUEST, rejected.getStatusCode());
        verify(motorCatalog, never()).findChallenge(any());
    }

    @Test
    @DisplayName("con Courses caído no crea job ni nodo; al volver, crea el nodo (sin IA) o el job (con IA)")
    void handleStartable_shouldCreateNothingWhileCoursesIsDown_andRetryAfterwards() {
        SectionEntity section = section();
        when(sections.findById(sectionId)).thenReturn(Optional.of(section));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(0L);
        when(jobs.existsBySectionIdAndActiveSlotIsNotNull(sectionId)).thenReturn(false);
        when(aiPolicy.isAiEnabled(courseCohortId))
                .thenThrow(new IllegalStateException("503"))
                .thenReturn(false)
                .thenReturn(true);
        when(nodes.existsBySectionAndNameIgnoreCase(any(), any())).thenReturn(false);
        when(nodes.maxSortOrderInSection(sectionId)).thenReturn(0);
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(jobs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.handleStartable(event());
        verify(nodes, never()).save(any());
        verify(jobs, never()).save(any());

        service.handleStartable(event());
        verify(nodes).save(any());
        verify(jobs, never()).save(any());

        service.handleStartable(event());
        verify(jobs).save(any());
    }

    @Test
    @DisplayName("reconcile crea el nodo de cada sección con desafío publicado, oculta o no, y saltea las demás con su motivo")
    void reconcile_shouldCreateNodeAndReportSkips() {
        SectionEntity ready = section();
        SectionEntity withRecovery = otherSection(UUID.randomUUID(), true);
        SectionEntity hidden = otherSection(UUID.randomUUID(), false);
        SectionEntity empty = otherSection(UUID.randomUUID(), true);
        SectionEntity deleted = otherSection(UUID.randomUUID(), true);
        RoadmapEntity roadmap = ready.getRoadmap();
        when(roadmaps.findAllByCourseCohortId(courseCohortId)).thenReturn(List.of(roadmap));
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap))
                .thenReturn(List.of(ready, withRecovery, hidden, empty, deleted));
        when(nodes.countRecoveryNodesInSection(any())).thenReturn(0L);
        when(nodes.countRecoveryNodesInSection(withRecovery.getId())).thenReturn(1L);
        when(nodes.countDeletedRecoveryNodesInSection(any())).thenReturn(0L);
        when(nodes.countDeletedRecoveryNodesInSection(deleted.getId())).thenReturn(1L);
        NodeEntity published = new NodeEntity();
        published.setType(NodeType.PRACTICAL_CHALLENGE);
        published.setAvailable(true);
        published.setChallengePublished(true);
        published.setChallengeId(challengeId);
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(published));
        NodeEntity publishedInHidden = new NodeEntity();
        publishedInHidden.setType(NodeType.THEORETICAL_CHALLENGE);
        publishedInHidden.setAvailable(true);
        publishedInHidden.setChallengePublished(true);
        publishedInHidden.setChallengeId(UUID.randomUUID());
        when(nodes.findChallengeNodesBySectionId(hidden.getId())).thenReturn(List.of(publishedInHidden));
        when(nodes.findChallengeNodesBySectionId(empty.getId())).thenReturn(List.of());
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(false);
        when(nodes.existsBySectionAndNameIgnoreCase(any(), any())).thenReturn(false);
        when(nodes.maxSortOrderInSection(sectionId)).thenReturn(0);
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.reconcile(courseCohortId);

        assertEquals(2, result.created());
        assertEquals(0, result.jobs());
        assertEquals(List.of("has-recovery", "no-published-challenge", "recovery-deleted"),
                result.skipped().stream().map(skipped -> skipped.reason()).toList());
    }

    @Test
    @DisplayName("reconcile con Courses caído no crea nada y lo informa; archivado responde 409")
    void reconcile_shouldReportCoursesUnavailable_andRejectArchived() {
        SectionEntity ready = section();
        RoadmapEntity roadmap = ready.getRoadmap();
        when(roadmaps.findAllByCourseCohortId(courseCohortId)).thenReturn(List.of(roadmap));
        when(sections.findByRoadmapOrderBySortOrderAsc(roadmap)).thenReturn(List.of(ready));
        NodeEntity published = new NodeEntity();
        published.setType(NodeType.THEORETICAL_CHALLENGE);
        published.setAvailable(true);
        published.setChallengePublished(true);
        published.setChallengeId(challengeId);
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(published));
        when(aiPolicy.isAiEnabled(courseCohortId)).thenThrow(new IllegalStateException("503"));

        var result = service.reconcile(courseCohortId);

        assertEquals("courses-unavailable", result.skipped().get(0).reason());
        verify(nodes, never()).save(any());
        verify(jobs, never()).save(any());

        roadmap.setArchived(true);
        ApiException archived = assertThrows(ApiException.class, () -> service.reconcile(courseCohortId));
        assertEquals(HttpStatus.CONFLICT, archived.getStatusCode());
    }

    private NodeEntity publishedTheoreticalNode() {
        NodeEntity published = new NodeEntity();
        published.setType(NodeType.THEORETICAL_CHALLENGE);
        published.setAvailable(true);
        published.setChallengePublished(true);
        published.setChallengeId(challengeId);
        return published;
    }

    @Test
    @DisplayName("con Courses caído deja la sección marcada para el reintento, sin crear nada")
    void handleStartable_shouldMarkTheSectionPending_whenCoursesDoesNotAnswer() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(aiPolicy.isAiEnabled(courseCohortId)).thenThrow(new IllegalStateException("503"));

        service.handleStartable(event());

        verify(pending).mark(org.mockito.ArgumentMatchers.eq(sectionId), any());
        verify(nodes, never()).save(any());
        verify(jobs, never()).save(any());
    }

    @Test
    @DisplayName("el reintento decide la recuperación cuando Courses ya responde y quita la marca")
    void retryPending_shouldProvisionAndClear_whenCoursesAnswersNow() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(publishedTheoreticalNode()));
        when(aiPolicy.isAiEnabled(courseCohortId)).thenReturn(false);
        when(nodes.existsBySectionAndNameIgnoreCase(any(), any())).thenReturn(false);
        when(nodes.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        boolean decided = service.retryPending(sectionId);

        assertTrue(decided);
        ArgumentCaptor<NodeEntity> captor = ArgumentCaptor.forClass(NodeEntity.class);
        verify(nodes).save(captor.capture());
        assertEquals(LivesPolicy.RECOVERY, captor.getValue().getLivesPolicy());
        verify(pending).clear(sectionId);
    }

    @Test
    @DisplayName("el reintento conserva la marca mientras Courses sigue sin responder")
    void retryPending_shouldKeepTheMark_whileCoursesIsStillDown() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.findChallengeNodesBySectionId(sectionId)).thenReturn(List.of(publishedTheoreticalNode()));
        when(aiPolicy.isAiEnabled(courseCohortId)).thenThrow(new IllegalStateException("503"));

        boolean decided = service.retryPending(sectionId);

        assertFalse(decided);
        verify(pending, never()).clear(any());
        verify(nodes, never()).save(any());
    }

    @Test
    @DisplayName("el reintento limpia la marca de una sección que ya tiene su recuperación")
    void retryPending_shouldClear_whenTheSectionAlreadyHasItsRecovery() {
        when(sections.findById(sectionId)).thenReturn(Optional.of(section()));
        when(nodes.countRecoveryNodesInSection(sectionId)).thenReturn(1L);

        assertTrue(service.retryPending(sectionId));

        verify(pending).clear(sectionId);
        verify(aiPolicy, never()).isAiEnabled(any());
    }

    private SectionEntity otherSection(UUID id, boolean visible) {
        SectionEntity other = new SectionEntity();
        ReflectionTestUtils.setField(other, "id", id);
        other.setRoadmap(section().getRoadmap());
        other.setVisible(visible);
        return other;
    }

    private ChallengeStartable event() {
        return new ChallengeStartable(courseCohortId, roadmapId, sectionId, nodeId, challengeId,
                RecoveryModality.PRACTICAL);
    }

    private SectionEntity section() {
        RoadmapEntity roadmap = new RoadmapEntity();
        ReflectionTestUtils.setField(roadmap, "id", roadmapId);
        roadmap.setCourseCohortId(courseCohortId);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", sectionId);
        section.setRoadmap(roadmap);
        return section;
    }

    private RecoveryGenerationJobEntity job() {
        RecoveryGenerationJobEntity job = RecoveryGenerationJobEntity.queued(courseCohortId, roadmapId, sectionId,
                nodeId, challengeId, null, RecoveryModality.PRACTICAL, now);
        ReflectionTestUtils.setField(job, "id", UUID.randomUUID());
        return job;
    }
}
