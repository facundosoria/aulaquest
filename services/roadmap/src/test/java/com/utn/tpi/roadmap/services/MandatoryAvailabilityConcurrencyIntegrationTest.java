package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.fasterxml.jackson.databind.node.IntNode;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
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
import com.utn.tpi.roadmap.parameters.DynamicParameterCache;
import com.utn.tpi.roadmap.parameters.ParameterCatalog;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.StudentMandatoryAvailabilityRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

/**
 * Pruebas H2 de concurrencia y paginación keyset del recálculo de
 * disponibilidad (#252).
 */
@SpringBootTest
class MandatoryAvailabilityConcurrencyIntegrationTest {

    /** Cálculo y escritura de disponibilidad; se espía para ordenar la carrera. */
    @MockitoSpyBean
    private MandatoryAvailabilityService availabilityService;

    /** Recálculo por lotes. */
    @Autowired
    private MandatoryAvailabilityRecalculator recalculator;

    /** Parámetros dinámicos (tamaño de lote). */
    @Autowired
    private DynamicParameterCache parameters;

    /** Estado deduplicado. */
    @Autowired
    private StudentMandatoryAvailabilityRepository availabilityRepository;

    /** Matrículas; se espía para dar de baja una fila entre lotes. */
    @MockitoSpyBean
    private StudentCourseRepository studentCourses;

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

    /** Completados. */
    @Autowired
    private CompletedNodeRepository completedNodes;

    @BeforeEach
    void resetSpies() {
        reset(availabilityService);
        reset(studentCourses);
    }

    @Test
    @DisplayName("Dos primeras emisiones concurrentes no violan el unique y no pierden el evento")
    void concurrentFirstEmissionDoesNotViolateUniqueAndEmitsOnce() throws Exception {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        seedChallenges(courseCohortId, studentId, 1);
        CyclicBarrier start = new CyclicBarrier(2);

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < 2; thread++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    OrganizationContext.withOrganization(TestOrganization.ID, () -> availabilityService.checkAndEmit(courseCohortId, studentId));
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        }

        StudentMandatoryAvailabilityEntity state = availabilityRepository
                .findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertThat(state.getMandatoryCompletedCount()).isZero();
        assertThat(state.getMandatoryAvailableCount()).isEqualTo(1);
        assertThat(eventsFor(studentId)).hasSize(1);
    }

    @Test
    @DisplayName("Un recálculo concurrente no pisa los contadores nuevos con una foto anterior al lock")
    void concurrentRecalculationKeepsNewestCounts() throws Exception {
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        List<NodeEntity> challenges = seedChallenges(courseCohortId, studentId, 2);
        availabilityService.checkAndEmit(courseCohortId, studentId);

        CountDownLatch staleCalculated = new CountDownLatch(1);
        CountDownLatch releaseStale = new CountDownLatch(1);
        doAnswer(invocation -> {
            Object counts = invocation.callRealMethod();
            if ("stale-recalculation".equals(Thread.currentThread().getName())) {
                staleCalculated.countDown();
                assertThat(releaseStale.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return counts;
        }).when(availabilityService).calculate(courseCohortId, studentId);

        try (ExecutorService pool = Executors.newFixedThreadPool(2,
                runnable -> new Thread(runnable, "recalculation"))) {
            Future<?> stale = pool.submit(() -> {
                Thread.currentThread().setName("stale-recalculation");
                OrganizationContext.withOrganization(TestOrganization.ID,
                        () -> availabilityService.checkAndEmit(courseCohortId, studentId));
                return null;
            });
            assertThat(staleCalculated.await(10, TimeUnit.SECONDS)).isTrue();

            completedNodes.saveAndFlush(CompletedNodeEntity.builder()
                    .studentId(studentId)
                    .nodeId(challenges.getFirst().getId())
                    .build());
            Future<?> newest = pool.submit(() -> {
                Thread.currentThread().setName("newest-recalculation");
                OrganizationContext.withOrganization(TestOrganization.ID,
                        () -> availabilityService.checkAndEmit(courseCohortId, studentId));
                return null;
            });
            waitForNewestToBlockOrFinish(newest);

            releaseStale.countDown();
            stale.get(20, TimeUnit.SECONDS);
            newest.get(20, TimeUnit.SECONDS);
        } finally {
            releaseStale.countDown();
        }

        StudentMandatoryAvailabilityEntity state = availabilityRepository
                .findByCourseCohortIdAndStudentId(courseCohortId, studentId)
                .orElseThrow();
        assertThat(state.getMandatoryCompletedCount()).isEqualTo(1);
        assertThat(state.getMandatoryAvailableCount()).isEqualTo(2);
        assertThat(eventsFor(studentId)).hasSize(2);
    }

    private static void waitForNewestToBlockOrFinish(Future<?> newest) throws Exception {
        try {
            newest.get(300, TimeUnit.MILLISECONDS);
        } catch (TimeoutException expected) {
            // El recálculo nuevo espera el lock que todavía tiene el recálculo viejo.
        }
    }

    @Test
    @DisplayName("Una baja entre lotes no saltea alumnos con paginación keyset")
    void keysetPaginationDoesNotSkipStudentsWhenARowIsDeactivatedBetweenBatches() {
        UUID courseCohortId = UUID.randomUUID();
        int originalBatchSize = parameters.integer(ParameterCatalog.BATCH_SIZE,
                ParameterCatalog.DEFAULT_BATCH_SIZE);
        parameters.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(2), 1000, true);
        try {
            List<UUID> studentIds = seedEnrollments(courseCohortId, 3);
            List<StudentCourseEntity> ordered = studentCourses.findActiveBatch(PageRequest.of(0, 1000)).stream()
                    .filter(enrollment -> courseCohortId.equals(enrollment.getCourseCohortId()))
                    .toList();
            assertThat(ordered).hasSize(3);
            List<StudentCourseEntity> firstBatch = List.of(ordered.get(0), ordered.get(1));
            UUID secondId = ordered.get(1).getId();

            AtomicBoolean firstCall = new AtomicBoolean(true);
            doAnswer(invocation -> {
                if (firstCall.compareAndSet(true, false)) {
                    studentCourses.deactivateIfLatestEvent(courseCohortId, ordered.getFirst().getStudentId(),
                            Instant.now());
                }
                return firstBatch;
            }).when(studentCourses).findActiveBatch(any(Pageable.class));

            recalculator.recalculateAllActive();

            verify(studentCourses).findActiveBatchAfter(eq(secondId), any(Pageable.class));
            for (UUID studentId : studentIds) {
                assertThat(availabilityRepository.findByCourseCohortIdAndStudentId(courseCohortId, studentId))
                        .as("disponibilidad del alumno %s", studentId)
                        .isPresent();
            }
        } finally {
            parameters.apply(ParameterCatalog.BATCH_SIZE, IntNode.valueOf(originalBatchSize), 1001, true);
        }
    }

    private List<NodeEntity> seedChallenges(UUID courseCohortId, UUID studentId, int challengeCount) {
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

        List<NodeEntity> created = new ArrayList<>();
        for (int index = 1; index <= challengeCount; index++) {
            NodeEntity node = new NodeEntity();
            node.setSection(section);
            node.setType(NodeType.THEORETICAL_CHALLENGE);
            node.setName("Desafío " + index);
            node.setSortOrder(index);
            node.setChallengeId(UUID.randomUUID());
            node.setMandatory(true);
            node.setLivesPolicy(LivesPolicy.STANDARD);
            node.setAvailable(true);
            created.add(nodes.saveAndFlush(node));
        }

        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseCohortId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        studentCourses.saveAndFlush(enrollment);
        return created;
    }

    private List<UUID> seedEnrollments(UUID courseCohortId, int count) {
        List<UUID> studentIds = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            UUID studentId = UUID.randomUUID();
            StudentCourseEntity enrollment = new StudentCourseEntity();
            enrollment.setCourseCohortId(courseCohortId);
            enrollment.setStudentId(studentId);
            enrollment.setActive(true);
            studentCourses.saveAndFlush(enrollment);
            studentIds.add(studentId);
        }
        return studentIds;
    }

    private List<OutboxEventEntity> eventsFor(UUID studentId) {
        return outbox.findAll().stream()
                .filter(event -> OutboxService.ROADMAP_MANDATORY_AVAILABILITY_CHANGED
                        .equals(event.getEventType()))
                .filter(event -> studentId.equals(event.getAggregateId()))
                .toList();
    }
}
