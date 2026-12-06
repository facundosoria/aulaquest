package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * V110 (#476) contra H2 con las migraciones reales: la forma de cada fuente de
 * {@code xp_movement} la garantiza la base, no solo el servicio. Una fila de
 * cofre con datos de desafío entraría al promedio del ranking o a las
 * consultas por nodo; una orden repetida pagaría dos veces.
 */
@SpringBootTest
class XpMovementMarketChestSchemaTest {

    private static final String INSERT = "INSERT INTO xp_movement (id, organization_id, event_id, course_cohort_id,"
            + " student_id, challenge_id, roadmap_id, xp, score, source_type, reference_id, recorded_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    @Autowired
    private JdbcTemplate jdbc;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    /**
     * Fila de cofre bien formada salvo lo que cada caso cambie.
     * @param challengeId desafío; null en un cofre
     * @param roadmapId roadmap; null en un cofre
     * @param xp XP del premio
     * @param score nota; null en un cofre
     * @param sourceType origen
     * @param referenceId orden de Mercado
     */
    private void insert(UUID challengeId, UUID roadmapId, long xp, Integer score, String sourceType,
                        String referenceId) {
        jdbc.update(INSERT, UUID.randomUUID(), TestOrganization.ID, UUID.randomUUID(), course, student,
                challengeId, roadmapId, xp, score, sourceType, referenceId, Timestamp.from(Instant.now()));
    }

    private void chest(String orderId, long xp) {
        insert(null, null, xp, null, "MARKET_CHEST", orderId);
    }

    @Nested
    @DisplayName("fila MARKET_CHEST")
    class MarketChestRow {

        @Test
        @DisplayName("se acepta sin desafío, roadmap, nodo, intento ni nota")
        void aWellFormedChestRowIsAccepted() {
            assertDoesNotThrow(() -> chest(UUID.randomUUID().toString(), 150L));
        }

        @Test
        @DisplayName("acepta un order_id numérico de órdenes viejas")
        void acceptsALegacyNumericOrderId() {
            assertDoesNotThrow(() -> chest("948213", 10L));
        }

        @Test
        @DisplayName("se rechaza sin reference_id")
        void requiresTheOrder() {
            assertThrows(DataIntegrityViolationException.class, () -> chest(null, 150L));
        }

        @Test
        @DisplayName("se rechaza con XP 0: un premio vacío no es un premio")
        void requiresPositiveXp() {
            assertThrows(DataIntegrityViolationException.class, () -> chest(UUID.randomUUID().toString(), 0L));
        }

        @Test
        @DisplayName("se rechaza con challenge_id")
        void rejectsAChallenge() {
            assertThrows(DataIntegrityViolationException.class,
                    () -> insert(UUID.randomUUID(), null, 150L, null, "MARKET_CHEST", "orden-1"));
        }

        @Test
        @DisplayName("se rechaza con roadmap_id: entraría al promedio de notas del ranking")
        void rejectsARoadmap() {
            assertThrows(DataIntegrityViolationException.class,
                    () -> insert(null, UUID.randomUUID(), 150L, null, "MARKET_CHEST", "orden-2"));
        }

        @Test
        @DisplayName("se rechaza con nota")
        void rejectsAScore() {
            assertThrows(DataIntegrityViolationException.class,
                    () -> insert(null, null, 150L, 90, "MARKET_CHEST", "orden-3"));
        }

        @Test
        @DisplayName("la misma orden no entra dos veces en la organización")
        void anOrderIsUniqueWithinTheOrganization() {
            String order = UUID.randomUUID().toString();
            chest(order, 150L);

            assertThrows(DataIntegrityViolationException.class, () -> chest(order, 150L));
        }
    }

    @Nested
    @DisplayName("fila CHALLENGE")
    class ChallengeRow {

        @Test
        @DisplayName("sin source_type explícito queda como CHALLENGE")
        void defaultsToChallenge() {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO xp_movement (id, organization_id, event_id, course_cohort_id, student_id,"
                    + " challenge_id, xp, recorded_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)", id, TestOrganization.ID,
                    UUID.randomUUID(), course, student, UUID.randomUUID(), 50L, Timestamp.from(Instant.now()));

            assertEquals("CHALLENGE", jdbc.queryForObject(
                    "SELECT source_type FROM xp_movement WHERE id = ?", String.class, id));
        }

        @Test
        @DisplayName("se sigue rechazando sin challenge_id")
        void stillRequiresAChallenge() {
            assertThrows(DataIntegrityViolationException.class,
                    () -> insert(null, null, 50L, null, "CHALLENGE", null));
        }

        @Test
        @DisplayName("muchas filas sin reference_id no chocan con el unique de la orden")
        void rowsWithoutReferenceDoNotCollide() {
            assertDoesNotThrow(() -> {
                insert(UUID.randomUUID(), null, 10L, null, "CHALLENGE", null);
                insert(UUID.randomUUID(), null, 20L, null, "CHALLENGE", null);
            });
        }
    }

    @Test
    @DisplayName("un origen desconocido se rechaza")
    void rejectsAnUnknownSource() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insert(null, null, 10L, null, "GIFT", "orden-4"));
    }
}
