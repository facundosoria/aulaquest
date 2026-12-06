package ar.edu.utn.frc.tup.p4.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Guards the HTTP wire convention (Skill Hub {@code snake-case-wire-java}, MIGRACION.md stages 2 and 3): every
 * multi-word component of an HTTP body record declares its snake_case name explicitly, both the bodies the engine
 * serves and the ones it exchanges with other micros. Kafka records in {@code shared/events} are deliberately not
 * scanned: they are snake_case too (contratos-kafka v8) and guarded by EventSerializationTest.
 */
class SnakeCaseContractTest {
    /** Root scanned for records; {@link #isHttpBody} decides which ones travel over HTTP. */
    private static final String ROOT_PACKAGE = "ar.edu.utn.frc.tup.p4";
    /** Bodies the engine serves. */
    private static final String SERVED_PACKAGE = ROOT_PACKAGE + ".shared.api";
    /** Provider integrations; their wire records live in each provider's {@code dto} subfolder. */
    private static final String PROVIDER_PACKAGE = ROOT_PACKAGE + ".shared.integration";
    /** Other HTTP bodies: the service-token client and the development stand-ins for providers. */
    private static final List<String> OTHER_BODY_PACKAGES = List.of(
            ROOT_PACKAGE + ".platform.config.dto",
            ROOT_PACKAGE + ".platform.stubs.dto");
    /** Names fixed by an external contract instead of computed. */
    private static final Map<String, String> CONTRACT_NAMES = Map.ofEntries(
            // Correction callback contract; the HMAC covers these exact bytes.
            Map.entry("ResultadoCorreccionRequest.aiUsageScore", "score_uso_ia"),
            Map.entry("ResultadoCorreccionRequest.idempotencyKey", "clave_idempotencia"),
            Map.entry("ResultadoCorreccionRequest.evaluatedAt", "evaluado_en"),
            Map.entry("CorrectionResultRequest.aiUsageScore", "score_uso_ia"),
            Map.entry("CorrectionResultRequest.idempotencyKey", "clave_idempotencia"),
            Map.entry("CorrectionResultRequest.evaluatedAt", "evaluado_en"),
            Map.entry("CorrectionRequest.attemptId", "intento_id"),
            Map.entry("CorrectionRequest.idempotencyKey", "clave_idempotencia"),
            Map.entry("CallbackTriggerRequest.aiUsageScore", "score_uso_ia"),
            // Deferred Tema 07 evaluation forwarded by Tema 05 (issue #245).
            Map.entry("AiEvaluationRequest.aiUsageScore", "score_uso_ia"),
            // Tema 05 answers the created attempt's id as "id".
            Map.entry("PracticalAttemptCreationResponse.attemptId", "id"),
            // Course grade summary distribution ranges (issue #358).
            Map.entry("CourseGradeScoreDistributionResponse.range0To19", "0-19"),
            Map.entry("CourseGradeScoreDistributionResponse.range20To39", "20-39"),
            Map.entry("CourseGradeScoreDistributionResponse.range40To59", "40-59"),
            Map.entry("CourseGradeScoreDistributionResponse.range60To79", "60-79"),
            Map.entry("CourseGradeScoreDistributionResponse.range80To100", "80-100"));
    /** Lower bound that catches a scan pointed at the wrong packages. */
    private static final int MIN_SCANNED_RECORDS = 40;

    @Test
    void everyMultiWordHttpComponentDeclaresItsSnakeCaseWireName() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));
        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (BeanDefinition definition : scanner.findCandidateComponents(ROOT_PACKAGE)) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            if (!isHttpBody(type.getPackageName())) {
                continue;
            }
            scanned++;
            for (RecordComponent component : type.getRecordComponents()) {
                String key = type.getSimpleName() + "." + component.getName();
                if (component.getAccessor().isAnnotationPresent(JsonAlias.class)
                        || component.isAnnotationPresent(JsonAlias.class)) {
                    violations.add(key + " -> @JsonAlias is not allowed on HTTP body records");
                }
                String expected = CONTRACT_NAMES.getOrDefault(key, toSnakeCase(component.getName()));
                if (expected.equals(component.getName())) {
                    continue;
                }
                JsonProperty declared = component.getAccessor().getAnnotation(JsonProperty.class);
                if (declared == null || !expected.equals(declared.value())) {
                    violations.add(key + " -> expected @JsonProperty(\"" + expected + "\")");
                }
            }
        }

        assertThat(scanned).as("scanned HTTP records").isGreaterThan(MIN_SCANNED_RECORDS);
        assertThat(violations).isEmpty();
    }

    @Test
    void attemptCriterionResponseSerializesGuidanceAndLanguageInSnakeCase() {
        ObjectMapper mapper = new ObjectMapper();
        AttemptCriterionResponse criterion = new AttemptCriterionResponse(
                "clarity", "Claridad", "Desc", CriterionSource.NON_DETERMINISTIC,
                new BigDecimal("100"), new BigDecimal("100"), false, null, null,
                new BigDecimal("85"), new BigDecimal("85"), "Buen trabajo",
                "Evalua legibilidad", "es");

        JsonNode tree = mapper.valueToTree(criterion);

        assertThat(tree.has("scoring_guidance")).isTrue();
        assertThat(tree.get("scoring_guidance").asText()).isEqualTo("Evalua legibilidad");
        assertThat(tree.has("feedback_language")).isTrue();
        assertThat(tree.get("feedback_language").asText()).isEqualTo("es");
        assertThat(tree.has("scoringGuidance")).isFalse();
        assertThat(tree.has("feedbackLanguage")).isFalse();
    }

    @Test
    void attemptRectificationSummaryAndCriteriaSerializeInSnakeCaseWithKindAndCapped() {
        ObjectMapper mapper = new ObjectMapper();
        AttemptRectifiedCriterionResponse row = new AttemptRectifiedCriterionResponse(
                "STYLE", "Style", null, CriterionSource.DETERMINISTIC,
                new BigDecimal("20"), new BigDecimal("20"), false, null, null,
                new BigDecimal("100"), BigDecimal.ZERO, null, null, null, "DIMENSION", Boolean.TRUE);
        AttemptRectificationSummaryResponse summary = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("39.20"), Instant.parse("2026-10-20T10:00:00Z"),
                List.of(row), "APPLIED", Boolean.TRUE);

        JsonNode tree = mapper.valueToTree(summary);

        assertThat(tree.get("result_revision").asInt()).isEqualTo(2);
        assertThat(tree.get("source").asText()).isEqualTo("PRACTICAL");
        assertThat(tree.get("source_revision").asInt()).isEqualTo(2);
        assertThat(tree.get("source_quality").decimalValue()).isEqualByComparingTo("39.20");
        assertThat(tree.has("rectified_at")).isTrue();
        assertThat(tree.get("status").asText()).isEqualTo("APPLIED");
        assertThat(tree.get("required_minimums_met").asBoolean()).isTrue();
        assertThat(tree.has("requiredMinimumsMet")).isFalse();
        JsonNode item = tree.get("criteria").get(0);
        assertThat(item.get("criterion_id").asText()).isEqualTo("STYLE");
        assertThat(item.get("effective_weight").decimalValue()).isEqualByComparingTo("20");
        assertThat(item.get("not_applicable").asBoolean()).isFalse();
        assertThat(item.get("kind").asText()).isEqualTo("DIMENSION");
        assertThat(item.get("capped").asBoolean()).isTrue();
        assertThat(item.has("criterionId")).isFalse();
        assertThat(item.has("effectiveWeight")).isFalse();
        assertThat(item.has("notApplicable")).isFalse();

        AttemptRectificationSummaryResponse baseline = new AttemptRectificationSummaryResponse(
                1, "PRACTICAL", 1, null, null, List.of(), "PENDING");
        JsonNode baselineTree = mapper.valueToTree(baseline);
        assertThat(baselineTree.has("required_minimums_met")).isTrue();
        assertThat(baselineTree.get("required_minimums_met").isNull()).isTrue();
        assertThat(baselineTree.has("requiredMinimumsMet")).isFalse();
    }

    @Test
    void economicBreakdownAndAccountingOutcomeDtosAreScannedWithoutViolations() throws Exception {
        List<String> expectedDtos = List.of(
                SERVED_PACKAGE + ".attempts.AttemptEconomicBreakdownResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicLivesResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicCoinsResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicItemsResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicItemSummaryResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicItemEntryResponse",
                SERVED_PACKAGE + ".attempts.AttemptEconomicAccountNowResponse",
                PROVIDER_PACKAGE + ".market.dto.AccountingEconomicOutcomeResponse",
                PROVIDER_PACKAGE + ".market.dto.AccountingAttemptEffect",
                PROVIDER_PACKAGE + ".market.dto.AccountingLivesEffect",
                PROVIDER_PACKAGE + ".market.dto.AccountingCoinsEffect",
                PROVIDER_PACKAGE + ".market.dto.AccountingItemsEffect",
                PROVIDER_PACKAGE + ".market.dto.AccountingItemEntry",
                PROVIDER_PACKAGE + ".market.dto.AccountingAccountNow");
        for (String className : expectedDtos) {
            Class<?> type = Class.forName(className);
            assertThat(type.isRecord()).as(className).isTrue();
            assertThat(isHttpBody(type.getPackageName())).as(className).isTrue();
            for (RecordComponent component : type.getRecordComponents()) {
                String expected = toSnakeCase(component.getName());
                if (!expected.equals(component.getName())) {
                    JsonProperty declared = component.getAccessor().getAnnotation(JsonProperty.class);
                    assertThat(declared).as(className + "." + component.getName()).isNotNull();
                    assertThat(declared.value()).isEqualTo(expected);
                }
            }
        }
    }

    private static boolean isHttpBody(String packageName) {
        return packageName.startsWith(SERVED_PACKAGE)
                || packageName.startsWith(PROVIDER_PACKAGE) && packageName.endsWith(".dto")
                || OTHER_BODY_PACKAGES.contains(packageName);
    }

    /** Matches the front's camelToSnake for names with one capital per word, the only kind the engine uses. */
    static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
