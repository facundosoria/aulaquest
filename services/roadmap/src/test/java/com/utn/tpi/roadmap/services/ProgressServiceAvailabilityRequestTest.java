package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Un evento duplicado no vuelve a escribir el ledger, pero tampoco puede
 * saltearse el pedido idempotente de recálculo de disponibilidad (#252,
 * Tema 11): el primer intento pudo no haber llegado a emitirlo.
 */
@SpringBootTest
class ProgressServiceAvailabilityRequestTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private XpMovementRepository movements;

    @MockitoBean
    private MandatoryAvailabilityRecalculator recalculator;

    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        UUID sectionId = graphService.createSection(course, new SectionRequest("Availability", 1)).id();
        graphService.createNode(sectionId,
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "node", 1, challengeId, false,
                        LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null));
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        enrollment.setLives(3);
        studentCourses.save(enrollment);
    }

    @Test
    void negativeXpIsRejectedBeforeWritingTheLedgerOrTotalXp() {
        UUID invalidEvent = UUID.randomUUID();
        ChallengeResult result = new ChallengeResult(course, student, challengeId, -1, false, true);

        assertThrows(NonRetryableEventException.class,
                () -> progressService.recordResult(invalidEvent, result));

        assertEquals(0, movements.findByStudentIdAndCourseCohortId(student, course, PageRequest.of(0, 10))
                .getTotalElements());
        assertEquals(0, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
    }

    @Test
    void duplicateEventStillRequestsAvailabilityWithoutDuplicatingLedgerOrXp() {
        ChallengeResult result = new ChallengeResult(course, student, challengeId, 250, false, true);

        progressService.recordResult(eventId, result);
        progressService.recordResult(eventId, result);

        assertEquals(1, movements.findByStudentIdAndCourseCohortId(student, course, PageRequest.of(0, 10))
                .getTotalElements());
        assertEquals(250, studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow()
                .getTotalXp());
        verify(recalculator, times(2)).recalculateStudent(course, student);
    }
}
