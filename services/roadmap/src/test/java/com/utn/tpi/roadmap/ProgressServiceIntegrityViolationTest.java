package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

/**
 * ALTA-2 del review: el listener solo puede tratar como duplicado (H3) la
 * violación del unique de {@code xp_movement.event_id}. Cualquier otra
 * {@link DataIntegrityViolationException} (otra restricción, un insert
 * concurrente distinto) tiene que llegar intacta a quien llama, para que
 * {@code KafkaConsumerConfig} la reintente en vez de descartarla en silencio.
 * Usa {@code XpMovementRepository} mockeado: reproducir en H2 una violación de
 * integridad que NO sea el unique de {@code event_id} no es práctico desde la
 * API pública de {@code ProgressService}.
 */
@SpringBootTest
class ProgressServiceIntegrityViolationTest {

    @Autowired
    private GraphService graphService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    @MockitoBean
    private XpMovementRepository movements;

    private RoadmapEventListener listener;

    /** Confirmación manual: en tests directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private UUID challengeId;

    private UUID nodeId;

    @BeforeEach
    void setUp() {
        listener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        challengeId = UUID.randomUUID();
        SectionResponse section = graphService.createSection(course, new SectionRequest("Intro", 1));
        nodeId = graphService.createNode(section.id(),
                new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"n1",1,challengeId,false,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null))
                        .id();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    @Test
    void integrityViolationThatIsNotTheEventDuplicateIsNotSwallowed() {
        when(movements.existsByEventId(any())).thenReturn(false);
        org.hibernate.exception.ConstraintViolationException cve =
                new org.hibernate.exception.ConstraintViolationException("otra restriccion", null, "uq_other_constraint");
        when(movements.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("otra restriccion", cve));

        assertThrows(DataIntegrityViolationException.class,
                () -> listener.onChallengeClosureEvent(closureEnvelope(UUID.randomUUID(), UUID.randomUUID()), ack));
    }

    @Test
    void eventConstraintWithAttemptIdentityRequiresRetryAndEvidence() {
        when(movements.existsByEventId(any())).thenReturn(false);
        org.hibernate.exception.ConstraintViolationException cve =
                new org.hibernate.exception.ConstraintViolationException("choque", null, "public.uq_xp_movement_event_id");
        when(movements.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("choque de event_id", cve));

        // El cierre vigente tiene identidad de intento: el consumidor debe reintentar
        // para releer la evidencia, no confirmar solo por el nombre del constraint.
        assertThrows(DataIntegrityViolationException.class,
                () -> listener.onChallengeClosureEvent(closureEnvelope(UUID.randomUUID(), UUID.randomUUID()), ack));
    }

    @Test
    void closureStoresAttemptFieldsOnFirstPassAndPostPassRepeat() {
        when(movements.existsByEventId(any())).thenReturn(false);
        UUID attemptId = UUID.randomUUID();
        String first = closureEnvelope(UUID.randomUUID(), attemptId);
        String repeated = closureEnvelope(UUID.randomUUID(), attemptId);

        listener.onChallengeClosureEvent(first, ack);
        listener.onChallengeClosureEvent(repeated, ack);

        var captured = forClass(XpMovementEntity.class);
        verify(movements, org.mockito.Mockito.times(2)).saveAndFlush(captured.capture());
        XpMovementEntity initial = captured.getAllValues().get(0);
        XpMovementEntity repeat = captured.getAllValues().get(1);
        assertEquals(attemptId, initial.getAttemptId());
        assertEquals(1, initial.getResultRevision());
        assertEquals("APPROVED", initial.getStatus());
        assertEquals(nodeId, initial.getNodeId());
        assertEquals(1, initial.getAttemptNumber());
        assertFalse(initial.isPostPassRepeat());
        assertEquals(attemptId, repeat.getAttemptId());
        assertEquals(1, repeat.getResultRevision());
        assertEquals("APPROVED", repeat.getStatus());
        assertEquals(nodeId, repeat.getNodeId());
        assertEquals(1, repeat.getAttemptNumber());
        assertTrue(repeat.isPostPassRepeat());
        assertEquals(0, repeat.getXp());
    }

    @Test
    void integrityViolationWithNullConstraintNameIsNotSwallowed() {
        when(movements.existsByEventId(any())).thenReturn(false);
        org.hibernate.exception.ConstraintViolationException cve =
                new org.hibernate.exception.ConstraintViolationException("sin nombre", null, null);
        when(movements.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("sin nombre", cve));

        assertThrows(DataIntegrityViolationException.class,
                () -> listener.onChallengeClosureEvent(closureEnvelope(UUID.randomUUID(), UUID.randomUUID()), ack));
    }

    private String closureEnvelope(UUID eventId, UUID attemptId) {
        return """
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "timestamp": "2026-09-02T19:30:00Z", "producer": "tema-03-challenges-service",
                  "payload": {
                    "resources": {"xp": 250}, "id_user": "%s", "id_course": "%s",
                    "id_node": "%s", "id_attempt": "%s", "challenge_id": "%s",
                    "result": {"status": "APPROVED", "score": 85, "attempt_number": 1}
                  }
                }
                """.formatted(eventId, student, course, nodeId, attemptId, challengeId);
    }
}
