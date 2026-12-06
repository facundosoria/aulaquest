package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the Kafka/outbox payload casing: contratos-kafka v8 makes every event field snake_case
 * ({@code course_id}, {@code student_id}, …), envelope included. The service uses no global
 * Jackson naming strategy; each field is fixed with an explicit {@code @JsonProperty}.
 */
@SpringBootTest
class EventPayloadCasingTest {

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private Environment environment;

    @Test
    void no_global_jackson_naming_strategy_is_configured() {
        assertThat(environment.getProperty("spring.jackson.property-naming-strategy")).isNull();
    }

    @Test
    void cohort_travels_under_both_names_with_the_same_value() throws Exception {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();

        for (Object payload : List.of(
                new NodeCompletedPayload(course, student, UUID.randomUUID(), null, UUID.randomUUID()),
                new NodeUnlockedPayload(course, student, UUID.randomUUID()),
                new BadgeAwardedPayload(course, student, UUID.randomUUID()))) {
            JsonNode json = mapper.readTree(mapper.writeValueAsString(payload));

            assertThat(json.get("course_cohort_id").asText()).isEqualTo(course.toString());
            assertThat(json.get("course_id").asText()).isEqualTo(course.toString());
        }
    }

    @Test
    void produced_payloads_are_snake_case() throws Exception {
        UUID course = UUID.randomUUID();
        UUID student = UUID.randomUUID();

        String completed = mapper.writeValueAsString(
                new NodeCompletedPayload(course, student, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        assertThat(completed)
                .contains("\"course_id\"", "\"student_id\"", "\"node_id\"", "\"challenge_id\"", "\"section_id\"")
                .doesNotContain("courseId", "studentId", "nodeId", "challengeId", "sectionId");

        String unlocked = mapper.writeValueAsString(
                new NodeUnlockedPayload(course, student, UUID.randomUUID()));
        assertThat(unlocked)
                .contains("\"course_id\"", "\"student_id\"", "\"node_id\"")
                .doesNotContain("courseId", "studentId", "nodeId");

        String badge = mapper.writeValueAsString(
                new BadgeAwardedPayload(course, student, UUID.randomUUID()));
        assertThat(badge)
                .contains("\"course_id\"", "\"student_id\"", "\"badge_id\"")
                .doesNotContain("courseId", "studentId", "badgeId");

        String availability = mapper.writeValueAsString(
                new RoadmapMandatoryAvailabilityPayload(student, course, 7, 10, 3, java.time.Instant.now()));
        assertThat(availability)
                .contains("\"student_id\"", "\"course_cohort_id\"", "\"mandatory_completed_count\"",
                        "\"mandatory_available_count\"", "\"optional_available_count\"", "\"occurred_at\"")
                .doesNotContain("studentId", "courseCohortId", "mandatoryCompletedCount",
                        "mandatoryAvailableCount", "optionalAvailableCount", "occurredAt");
    }
}
