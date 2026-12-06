package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.UnlockOrigin;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.GraphService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Migraciones que acompañan el cambio de reglas de desbloqueo: el rellenado de
 * {@code xp_movement.node_id} en cierres anteriores a V66 (V82) y la limpieza de las filas
 * {@code RULE_CHANGE} de {@code node_unlock} (V84). Se ejecuta el SQL de cada migración sobre
 * filas sembradas a mano, porque Flyway ya corrió sobre una base vacía al arrancar el contexto.
 */
@SpringBootTest
class LegacyUnlockMigrationsTest {

    private static final String BACKFILL = "db/migration/V82__xp_movement_node_id_backfill.sql";

    private static final String DROP_RULE_CHANGE = "db/migration/V84__node_unlock_drop_rule_change.sql";

    @Autowired
    private GraphService graphService;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private NodeUnlockRepository nodeUnlocks;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactions;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private SectionResponse section;

    @BeforeEach
    void setUp() {
        section = graphService.createSection(course, new SectionRequest("Intro", 1));
    }

    @Test
    void aClosureBeforeV66GetsTheNodeThatHoldsItsChallenge() {
        UUID challenge = UUID.randomUUID();
        UUID node = newNode(1, challenge);
        UUID movement = legacyMovement(challenge, section.id());

        run(BACKFILL);

        assertEquals(node, nodeIdOf(movement));
    }

    @Test
    void aChallengeRepeatedInTheSectionIsLeftUntouched() {
        UUID challenge = UUID.randomUUID();
        newNode(1, challenge);
        newNode(2, challenge);
        UUID movement = legacyMovement(challenge, section.id());

        run(BACKFILL);

        assertNull(nodeIdOf(movement));
    }

    @Test
    void aClosureWithoutSectionIsLeftUntouched() {
        UUID challenge = UUID.randomUUID();
        newNode(1, challenge);
        UUID movement = legacyMovement(challenge, null);

        run(BACKFILL);

        assertNull(nodeIdOf(movement));
    }

    @Test
    void theBackfillKeepsTheResultOfTheClosure() {
        UUID challenge = UUID.randomUUID();
        newNode(1, challenge);
        UUID movement = legacyMovement(challenge, section.id());

        run(BACKFILL);

        XpMovementEntity row = movements.findById(movement).orElseThrow();
        assertEquals(40, row.getXp());
        assertEquals(student, row.getStudentId());
    }

    @Test
    void theRuleChangeFreezeRowsAreDeletedAndTheOthersStay() {
        UUID frozenNode = newNode(1, UUID.randomUUID());
        UUID progressNode = newNode(2, UUID.randomUUID());
        insertUnlock(frozenNode, "RULE_CHANGE");
        insertUnlock(progressNode, UnlockOrigin.PROGRESS.name());

        run(DROP_RULE_CHANGE);

        assertFalse(nodeUnlocks.existsByStudentIdAndNodeId(student, frozenNode));
        assertTrue(nodeUnlocks.existsByStudentIdAndNodeId(student, progressNode));
    }

    private void run(String script) {
        new ResourceDatabasePopulator(new ClassPathResource(script)).execute(dataSource);
    }

    private UUID nodeIdOf(UUID movementId) {
        return movements.findById(movementId).orElseThrow().getNodeId();
    }

    private UUID legacyMovement(UUID challenge, UUID sectionId) {
        return movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(student)
                .challengeId(challenge)
                .sectionId(sectionId)
                .xp(40)
                .build()).getId();
    }

    private void insertUnlock(UUID nodeId, String origin) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                nodeUnlocks.insertIfAbsent(UUID.randomUUID(), student, nodeId, origin, null, null, Instant.now()));
    }

    private UUID newNode(int sortOrder, UUID challengeId) {
        return graphService.createNode(section.id(), new NodeRequest(NodeType.PRACTICAL_CHALLENGE,
                "n" + sortOrder, sortOrder, challengeId, false, LivesPolicy.STANDARD,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null)).id();
    }
}
