package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class WellbeingMessageSeedTest {

    private static final String MIGRATION = "db/migration/V72__seed_wellbeing_messages.sql";

    @Test
    void seedsAMessageForEveryStateAndComponentAndThePromotionThreshold() {
        String sql = migrationSql();
        for (String state : new String[] {"TRISTE", "NEUTRO", "FELIZ"}) {
            for (String component : new String[] {"AVANCE", "XP", "VIDAS", "CONSTANCIA", "IA", "GENERAL"}) {
                assertTrue(sql.contains("'" + state + "." + component + "'"), state + "." + component);
            }
        }
        assertTrue(sql.contains("promocion_aplica"));
        assertTrue(sql.contains("sin_vidas"));
        assertTrue(sql.contains("promotion_percentile_min = 80"));
        assertTrue(sql.contains("display_name"));
    }

    private static String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }
}
