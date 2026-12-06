package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryAccountNotFoundException;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.HealthDtos.StudentHealth;
import com.utn.tpi.roadmap.dtos.LevelDtos.StudentLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentHealthServiceTest {

    @Mock
    private NodeProgressService progress;

    @Mock
    private LevelService levels;

    @Mock
    private InventoryClient inventory;

    @InjectMocks
    private StudentHealthService service;

    private final UUID courseId = UUID.randomUUID();
    private final UUID roadmapId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final RoadmapRef ref = RoadmapRef.primaryOf(courseId, roadmapId);

    @Test
    void composesProgressXpLivesAndStreak() {
        when(progress.healthSummary(ref, studentId, Set.of(), true))
                .thenReturn(new NodeProgressService.HealthSummary(3, 10, 1250, false,
                        new StreakService.StreakView(5, 9)));
        when(levels.levelForXp(courseId, 1250)).thenReturn(new StudentLevel(4, 1250, 1000,
                1500L, 250L, false));
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 2, 1));

        StudentHealth health = service.healthFor(ref, studentId, Set.of(), true);

        assertEquals(3, health.progress().completedNodes());
        assertEquals(10, health.progress().totalNodes());
        assertEquals(30.0, health.progress().progressPct());
        assertEquals(1250, health.xp().total());
        assertEquals(4, health.xp().level());
        assertEquals(2, health.lives().current());
        assertEquals(5, health.streak().current());
        assertEquals(9, health.streak().max());
        verify(progress).healthSummary(ref, studentId, Set.of(), true);
        verify(levels).levelForXp(courseId, 1250);
    }

    @Test
    void unavailableAccountingProducesNullLivesAndKeepsOtherHealth() {
        when(progress.healthSummary(ref, studentId, null, false))
                .thenReturn(new NodeProgressService.HealthSummary(0, 0, 0, true, null));
        when(levels.levelForXp(courseId, 0)).thenReturn(new StudentLevel(1, 0, 0,
                500L, 500L, false));
        when(inventory.fetchLives(courseId, studentId)).thenThrow(new InventoryUnavailableException(
                new IllegalStateException("accounting unavailable")));

        StudentHealth health = service.healthFor(ref, studentId, null, false);

        assertEquals(0.0, health.progress().progressPct());
        assertNull(health.lives());
        assertNull(health.streak());
        assertEquals(0, health.xp().total());
    }

    @Test
    void doesNotHideAccountingAccountNotFound() {
        when(progress.healthSummary(ref, studentId, null, false))
                .thenReturn(new NodeProgressService.HealthSummary(0, 0, 0, false, null));
        when(levels.levelForXp(courseId, 0)).thenReturn(new StudentLevel(1, 0, 0,
                500L, 500L, false));
        InventoryAccountNotFoundException rejected = new InventoryAccountNotFoundException(
                courseId, studentId, new IllegalStateException("account not found"));
        when(inventory.fetchLives(courseId, studentId)).thenThrow(rejected);

        assertEquals(rejected, assertThrows(InventoryAccountNotFoundException.class,
                () -> service.healthFor(ref, studentId, null, false)));
    }

    @Test
    void resolvesLevelFromTheXpOfTheRequestedRoadmapScope() {
        RoadmapRef roadmapScope = new RoadmapRef(courseId, roadmapId, true);
        when(progress.healthSummary(roadmapScope, studentId, null, false))
                .thenReturn(new NodeProgressService.HealthSummary(2, 4, 3500, false, null));
        when(levels.levelForXp(courseId, 3500)).thenReturn(new StudentLevel(7, 3500, 3000,
                4000L, 500L, false));
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 3, 0));

        StudentHealth health = service.healthFor(roadmapScope, studentId, null, false);

        assertEquals(3500, health.xp().total());
        assertEquals(7, health.xp().level());
        verify(levels).levelForXp(courseId, 3500);
    }

    @Test
    void excludesBoundaryNodesFromHealthPercentageAndHandlesBoundaryOnlyRoadmap() {
        when(progress.healthSummary(ref, studentId, null, true))
                .thenReturn(new NodeProgressService.HealthSummary(1, 1, 100, false, null),
                        new NodeProgressService.HealthSummary(0, 0, 100, false, null));
        when(levels.levelForXp(courseId, 100)).thenReturn(new StudentLevel(1, 100, 0, 500L, 400L, false));
        when(inventory.fetchLives(courseId, studentId)).thenReturn(new StudentLives(courseId, studentId, 2, 0));

        StudentHealth complete = service.healthFor(ref, studentId, null, true);
        StudentHealth boundaryOnly = service.healthFor(ref, studentId, null, true);

        assertEquals(100.0, complete.progress().progressPct());
        assertEquals(0, boundaryOnly.progress().completedNodes());
        assertEquals(0, boundaryOnly.progress().totalNodes());
        assertEquals(0.0, boundaryOnly.progress().progressPct());
    }

    @Test
    void keepsRemoteCallsOutsideTransactionsAndLocalHealthReadTransactional() throws Exception {
        assertNull(StudentHealthService.class.getMethod("healthFor", RoadmapRef.class, UUID.class,
                Set.class, boolean.class).getAnnotation(Transactional.class));
        assertNull(NodeProgressService.class.getMethod("healthSummary", RoadmapRef.class, UUID.class,
                Set.class, boolean.class).getAnnotation(Transactional.class));
        assertNull(LevelService.class.getMethod("levelForXp", UUID.class, long.class).getAnnotation(Transactional.class));
        assertNotNull(NodeProgressHealthReader.class.getMethod("read", RoadmapRef.class, UUID.class,
                Set.class, boolean.class, com.utn.tpi.roadmap.entities.StudentCourseEntity.class)
                .getAnnotation(Transactional.class));
    }
}
