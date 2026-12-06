package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionRequest;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OpenAnswerCorrectionBodyTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    @DisplayName("D24: tres criterios de 33,33 llegan al Tema 07 sumando 100 exacto; el resto va al primero (empate)")
    void roundingRemainderGoesToTheFirstHeaviestCriterion() {
        final OpenAnswerCorrectionRequest body = body(criteria("33.33", "33.33", "33.33"), null);

        assertEquals(List.of(new BigDecimal("33.34"), new BigDecimal("33.33"), new BigDecimal("33.33")),
                weights(body.criteria()));
        assertEquals(0, sum(body.criteria()).compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    @DisplayName("D24: el resto se suma al criterio de mayor peso, no al primero")
    void remainderGoesToTheHeaviestCriterion() {
        final OpenAnswerCorrectionRequest body = body(criteria("20", "50.00", "29.95"), null);

        assertEquals(List.of(new BigDecimal("20"), new BigDecimal("50.05"), new BigDecimal("29.95")),
                weights(body.criteria()));
        assertEquals(0, sum(body.criteria()).compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    @DisplayName("D24: una suma que ya es 100 viaja tal cual")
    void exactSumIsSentUnchanged() {
        final OpenAnswerCorrectionRequest body = body(criteria("50", "50"), null);

        assertEquals(List.of(new BigDecimal("50"), new BigDecimal("50")), weights(body.criteria()));
    }

    @Test
    @DisplayName("D24: un desvio fuera de la tolerancia no se corrige en silencio")
    void sumOutsideToleranceIsSentUnchanged() {
        final OpenAnswerCorrectionRequest body = body(criteria("33.30", "33.30", "33.30"), null);

        assertEquals(List.of(new BigDecimal("33.3"), new BigDecimal("33.3"), new BigDecimal("33.3")),
                weights(body.criteria()));
    }

    @Test
    @DisplayName("D24: las penalizaciones no se ajustan a 100, viajan como estan")
    void penaltiesAreNotNormalized() {
        final OpenAnswerCorrectionRequest body = body(criteria("50", "50"), criteria("33.33"));

        assertEquals(List.of(new BigDecimal("33.33")), weights(body.penalties()));
    }

    private static OpenAnswerCorrectionRequest body(final String criteriaJson, final String penaltiesJson) {
        final String criterion = "{\"rubric\":\"LIFO\",\"criteria\":" + criteriaJson
                + (penaltiesJson == null ? "" : ",\"penalties\":" + penaltiesJson) + "}";
        final SuggestionSource source = new SuggestionSource(UUID.randomUUID(), UUID.randomUUID(), 1L,
                Instant.parse("2026-11-16T00:00:00Z"), 1L, "Que es una pila?", criterion, "[]",
                null, null, null, null, UUID.randomUUID(), true);
        return OpenAnswerCorrectionBody.of(MAPPER, source, "Una estructura LIFO");
    }

    /** Arma el JSON de criterios con el peso de cada uno y sin mas datos. */
    private static String criteria(final String... weights) {
        final StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < weights.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"key\":\"c").append(i).append("\",\"name\":\"C").append(i)
                    .append("\",\"description\":\"d\",\"weight\":").append(weights[i]).append('}');
        }
        return json.append(']').toString();
    }

    private static List<BigDecimal> weights(final List<OpenAnswerCorrectionRequest.Criterion> criteria) {
        return criteria.stream().map(OpenAnswerCorrectionRequest.Criterion::weight).toList();
    }

    private static BigDecimal sum(final List<OpenAnswerCorrectionRequest.Criterion> criteria) {
        return criteria.stream().map(OpenAnswerCorrectionRequest.Criterion::weight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
