package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.XpMovementEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * V70: el cierre inicial no admite XP negativo ni XP objetivo negativo; las
 * rectificaciones conservan su delta compensatorio negativo (append-only).
 */
@SpringBootTest
class XpMovementBoundsIntegrationTest {

    @Autowired
    private XpMovementRepository movements;

    @Test
    void rejectsNegativeXpOnTheInitialClosure() {
        assertThrows(DataIntegrityViolationException.class,
                () -> movements.saveAndFlush(movement(-1L, 1, null)));
    }

    @Test
    void rejectsNegativeTargetExperience() {
        assertThrows(DataIntegrityViolationException.class,
                () -> movements.saveAndFlush(movement(250L, 1, -1L)));
    }

    @Test
    void allowsTheNegativeDeltaOfARectification() {
        XpMovementEntity rectification = movement(-100L, 2, 250L);

        movements.saveAndFlush(rectification);

        assertEquals(-100L, movements.findByEventId(rectification.getEventId()).orElseThrow().getXp());
    }

    private static XpMovementEntity movement(long xp, int revision, Long targetExperience) {
        return XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .xp(xp)
                .resultRevision(revision)
                .targetExperience(targetExperience)
                .build();
    }
}
