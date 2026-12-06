package com.utn.tpi.roadmap.contracts;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.BadgeDtos;
import com.utn.tpi.roadmap.dtos.GraphDtos;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards the HTTP wire convention (skill {@code snake-case-wire-java}): every multi-word
 * component of an HTTP DTO record declares its snake_case name explicitly with
 * {@code @JsonProperty}. Kafka events and Redis state are deliberately NOT scanned: their
 * contracts are camelCase and must not be renamed by a global Jackson naming strategy.
 *
 * <p>A global naming strategy is forbidden for the same reason: the Boot-managed mapper also
 * serializes Kafka payloads. The explicit annotation is scoped to the field where it is written.
 */
@SuppressWarnings("PMD.CommentSize")
class SnakeCaseContractTest {

    /** HTTP DTO packages; events, Redis and outbound client records stay out. */
    private static final String[] HTTP_DTO_PACKAGES = {
            "com.utn.tpi.roadmap.dtos",
            "com.utn.tpi.roadmap.common.web"
    };

    /** Records in {@code dtos} that are NOT on the HTTP wire (built from Kafka, internal). */
    private static final Set<String> NOT_HTTP = Set.of("ChallengeResult");

    /** Explicit wire name where the snake_case of the component is not the business name. */
    private static final Map<String, String> WIRE_OVERRIDES = Map.of(
            "RoadmapResponse.courseCohortId", "course_id",
            "StudentProgress.courseCohortId", "course_id",
            "InventoryView.courseCohortId", "course_id",
            "CohortSummaryView.activeLast7Days", "active_last_7_days",
            // T-57: la pantalla del profesor (front T-57.3) consume course_id, como RoadmapResponse.
            "CourseSettingsResponse.courseCohortId", "course_id",
            "RoadmapSummary.courseCohortId", "course_id"
    );

    @Test
    void every_multi_word_http_dto_component_declares_its_snake_case_wire_name() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Record.class));

        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (String pkg : HTTP_DTO_PACKAGES) {
            for (BeanDefinition definition : scanner.findCandidateComponents(pkg)) {
                Class<?> type = Class.forName(definition.getBeanClassName());
                if (NOT_HTTP.contains(type.getSimpleName())) {
                    continue;
                }
                scanned++;
                for (RecordComponent component : type.getRecordComponents()) {
                    String expected = wireName(type.getSimpleName(), component.getName());
                    if (expected.equals(component.getName())) {
                        continue;
                    }
                    JsonProperty declared = component.getAccessor().getAnnotation(JsonProperty.class);
                    if (declared == null || !expected.equals(declared.value())) {
                        violations.add(type.getSimpleName() + "." + component.getName()
                                + " -> expected @JsonProperty(\"" + expected + "\")");
                    }
                }
            }
        }

        assertThat(scanned).as("scanned HTTP DTO records").isGreaterThan(20);
        assertThat(violations).as("unannotated multi-word HTTP wire components").isEmpty();
    }

    @Test
    void http_dto_records_serialize_with_snake_case_names() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        String json = mapper.writeValueAsString(new GraphDtos.SectionRequest("Intro", 2));

        assertThat(json).contains("\"sort_order\":2").doesNotContain("sortOrder");
    }

    @Test
    void class_based_http_dto_serializes_with_snake_case_names() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        BadgeDtos.StudentBadge badge = BadgeDtos.StudentBadge.builder()
                .badgeId(java.util.UUID.randomUUID())
                .name("Constante")
                .description("x")
                .iconCode("generic_star")
                .iconTier(com.utn.tpi.roadmap.models.BadgeIconTier.GOLD)
                .criterionValue(500)
                .nodeId(java.util.UUID.randomUUID())
                .awardedAt(java.time.Instant.now())
                .build();

        String json = mapper.writeValueAsString(badge);

        assertThat(json)
                .contains("\"badge_id\"", "\"icon_code\"", "\"icon_tier\"", "\"criterion_value\"", "\"node_id\"", "\"awarded_at\"")
                .doesNotContain("badgeId", "iconCode", "iconTier", "criterionValue", "nodeId", "awardedAt");
    }

    private static String wireName(String recordName, String component) {
        String qualified = recordName + "." + component;
        if (WIRE_OVERRIDES.containsKey(qualified)) {
            return WIRE_OVERRIDES.get(qualified);
        }
        return WIRE_OVERRIDES.getOrDefault(component, toSnakeCase(component));
    }

    private static String toSnakeCase(String camel) {
        return camel.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }
}
