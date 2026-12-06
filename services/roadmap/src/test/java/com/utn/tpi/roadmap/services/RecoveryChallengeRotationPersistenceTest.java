package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RecoveryChallengeUseEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.events.ChallengeClosurePayload;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La rotación de un nodo de recuperación se ordena por el cierre del intento
 * ({@code result.completed_at}), no por el orden en que Roadmap consume los
 * eventos: un cierre viejo entregado tarde no hace que el gate repita el
 * desafío ya usado.
 */
@SpringBootTest
@Transactional
class RecoveryChallengeRotationPersistenceTest {

    /** Cierre más reciente de los dos intentos que registra la prueba. */
    private static final Instant LATEST_CLOSURE = Instant.parse("2026-11-08T10:00:00Z");

    /** Cierre anterior, que se entrega después del más reciente. */
    private static final Instant EARLIER_CLOSURE = LATEST_CLOSURE.minus(Duration.ofMinutes(30));

    /** Desafío del nodo de recuperación; queda fuera del pool rotado. */
    private static final UUID RECOVERY_CHALLENGE = new UUID(0L, 9L);

    @Autowired
    private RecoveryChallengeRotationService rotation;

    @Autowired
    private RecoveryChallengeResolver resolver;

    @Autowired
    private RecoveryChallengeUseRepository uses;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private RoadmapRepository roadmaps;

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID courseCohortId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    @Test
    @DisplayName("un cierre entregado fuera de orden no gana la rotación")
    void recordClosure_shouldRotateFromTheLatestClosure_whenTheClosureArrivesOutOfOrder()
            throws Exception {
        NodeEntity recovery = recoveryNode();
        List<UUID> candidates = Stream.of(new UUID(0L, 1L), new UUID(0L, 2L)).sorted().toList();
        UUID latestUsed = candidates.get(1);
        UUID earlierUsed = candidates.get(0);

        rotation.recordClosure(UUID.randomUUID(), payload(recovery, latestUsed, LATEST_CLOSURE));
        rotation.recordClosure(UUID.randomUUID(), payload(recovery, earlierUsed, EARLIER_CLOSURE));

        assertThat(usedAtByChallenge())
                .containsEntry(latestUsed, LATEST_CLOSURE)
                .containsEntry(earlierUsed, EARLIER_CLOSURE);
        assertThat(uses.findTopByStudentIdAndNodeIdOrderByUsedAtDescIdDesc(studentId, recovery.getId()))
                .hasValueSatisfying(use -> assertThat(use.getChallengeId()).isEqualTo(latestUsed));
        // Avanza desde el cierre más reciente, aunque su fila se haya insertado antes.
        assertThat(resolver.challengeFor(recovery, studentId)).contains(earlierUsed);
    }

    private Map<UUID, Instant> usedAtByChallenge() {
        return uses.findAll().stream().collect(Collectors.toMap(
                RecoveryChallengeUseEntity::getChallengeId,
                RecoveryChallengeUseEntity::getUsedAt));
    }

    private NodeEntity recoveryNode() {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(courseCohortId);
        roadmap.setPrimary(true);
        RoadmapEntity savedRoadmap = roadmaps.save(roadmap);
        SectionEntity section = new SectionEntity();
        section.setRoadmap(savedRoadmap);
        section.setName("Recuperación");
        section.setSortOrder(1);
        SectionEntity savedSection = sections.save(section);
        node(savedSection, LivesPolicy.STANDARD, new UUID(0L, 1L), 1);
        node(savedSection, LivesPolicy.STANDARD, new UUID(0L, 2L), 2);
        return node(savedSection, LivesPolicy.RECOVERY, RECOVERY_CHALLENGE, 3);
    }

    private NodeEntity node(SectionEntity section, LivesPolicy livesPolicy, UUID challengeId, int order) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setName("Nodo " + order);
        node.setType(NodeType.PRACTICAL_CHALLENGE);
        node.setSortOrder(order);
        node.setChallengeId(challengeId);
        node.setLivesPolicy(livesPolicy);
        return nodes.saveAndFlush(node);
    }

    private ChallengeClosurePayload payload(NodeEntity node, UUID challengeId, Instant completedAt)
            throws Exception {
        UUID attemptId = UUID.randomUUID();
        String json = """
                {
                  "resources": {"coins": 0, "xp": 0, "add_live": false, "subtract_live": false, "active_item": []},
                  "id_user": "%s",
                  "id_course": "%s",
                  "id_node": "%s",
                  "id_attempt": "%s",
                  "challenge_id": "%s",
                  "challenge_version": 1,
                  "challenge_type": "LIVES",
                  "content_type": "PRACTICAL",
                  "difficulty": "MEDIUM",
                  "mandatory": true,
                  "performed_by_user_id": "%s",
                  "performed_by_role": "STUDENT",
                  "result": {
                    "status": "DISAPPROVE",
                    "score": 40,
                    "completed_at": "%s",
                    "late": false,
                    "attempt_number": null,
                    "resolution_time": 10.0,
                    "started_at": null,
                    "submitted_at": null,
                    "approval_threshold": 60,
                    "max_attempts": 3,
                    "last_attempt": false,
                    "closure_reason": null,
                    "closure_detail": null
                  }
                }
                """.formatted(studentId, courseCohortId, node.getId(), attemptId, challengeId,
                studentId, completedAt);
        return mapper.readValue(json, ChallengeClosurePayload.class);
    }
}
