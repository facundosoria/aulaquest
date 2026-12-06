package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class WellbeingFeedbackSeedTest {

    private static final String MIGRATION = "db/migration/V73__wellbeing_metric_feedback.sql";

    @Test
    void seedsAPraiseAndASuggestionForEveryMetric() {
        String sql = migrationSql();
        for (String key : new String[] {
                "BIEN.AVANCE", "MAL.AVANCE", "BIEN.XP", "MAL.XP", "BIEN.VIDAS_CONSTANCIA",
                "MAL.VIDAS", "MAL.CONSTANCIA", "BIEN.IA", "MAL.IA"}) {
            assertTrue(sql.contains("'" + key + "'"), key);
        }
        assertTrue(sql.contains("hay_opcionales"));
        assertTrue(sql.contains("ir_a_desafios"));
        assertTrue(sql.contains("ir_al_tutor"));
        assertTrue(sql.contains("Ver Desafíos Disponibles"));
        assertTrue(sql.contains("Abrir Tutor de IA"));
        assertTrue(sql.contains("pausar los opcionales"));
        assertTrue(sql.contains("Tus vidas están al límite"));
        assertTrue(sql.contains("baja actividad en las últimas semanas"));
    }

    private static String migrationSql() {
        try {
            return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + MIGRATION, exception);
        }
    }
}
