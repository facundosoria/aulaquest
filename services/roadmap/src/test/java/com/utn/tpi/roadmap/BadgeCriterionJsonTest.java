package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.models.BadgeCriterion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * T-20.3: con el mapper que usa Spring MVC para leer los requests, un criterio
 * fuera del catálogo no se deserializa. Spring responde esa falla con 400
 * ({@code ApiExceptionHandler} extiende {@code ResponseEntityExceptionHandler}).
 */
@SpringBootTest
class BadgeCriterionJsonTest {

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void knownCriterionIsRead() {
        assertEquals(BadgeCriterion.LEVEL_REACHED, jsonMapper.readValue("\"LEVEL_REACHED\"", BadgeCriterion.class));
    }

    @Test
    void streakCriterionIsRead() {
        assertEquals(BadgeCriterion.MAX_STREAK, jsonMapper.readValue("\"MAX_STREAK\"", BadgeCriterion.class));
    }

    @Test
    void unknownCriterionIsRejected() {
        assertThrows(DatabindException.class, () -> jsonMapper.readValue("\"MAX_STREAK2\"", BadgeCriterion.class));
    }

    @Test
    void criterionIsCaseSensitive() {
        assertThrows(DatabindException.class, () -> jsonMapper.readValue("\"min_xp\"", BadgeCriterion.class));
    }
}
