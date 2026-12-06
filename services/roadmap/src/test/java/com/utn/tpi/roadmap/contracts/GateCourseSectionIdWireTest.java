package com.utn.tpi.roadmap.contracts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.dtos.ChallengeParameters;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Additive gate contract: {@code course_section_id} travels in snake_case, is informational only
 * and survives every copy method and every evaluator outcome (skill {@code snake-case-wire-java}).
 */
class GateCourseSectionIdWireTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID cohort = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @Test
    @DisplayName("an anchored unit exposes course_section_id on the wire")
    void gate_should_serializeCourseSectionId_when_unitIsAnchored() throws Exception {
        UUID sectionId = UUID.randomUUID();

        JsonNode json = mapper.valueToTree(evaluator().evaluate(node(sectionId), student, context(true, 1)));

        assertThat(json.get("eligible").asBoolean()).isTrue();
        assertThat(json.get("course_section_id").asText()).isEqualTo(sectionId.toString());
        assertThat(json.has("courseSectionId")).isFalse();
    }

    @Test
    @DisplayName("a manual unit serializes course_section_id as null")
    void gate_should_serializeNull_when_unitIsManual() throws Exception {
        JsonNode json = mapper.valueToTree(evaluator().evaluate(node(null), student, context(true, 1)));

        assertThat(json.get("eligible").asBoolean()).isTrue();
        assertThat(json.has("course_section_id")).isTrue();
        assertThat(json.get("course_section_id").isNull()).isTrue();
    }

    @Test
    @DisplayName("blocked results still carry course_section_id and the same reason")
    void gate_should_keepCourseSectionId_when_resultIsBlocked() {
        UUID sectionId = UUID.randomUUID();

        GateEvaluation notEnrolled = evaluator().evaluate(node(sectionId), student, context(false, 1));
        GateEvaluation noLives = evaluator().evaluate(node(sectionId), student, context(true, 0));

        assertThat(notEnrolled.reason()).isEqualTo(GateReason.NOT_ENROLLED);
        assertThat(notEnrolled.courseSectionId()).isEqualTo(sectionId);
        assertThat(noLives.reason()).isEqualTo(GateReason.NO_LIVES);
        assertThat(noLives.courseSectionId()).isEqualTo(sectionId);
    }

    @Test
    @DisplayName("reading evaluation also carries course_section_id")
    void gate_should_keepCourseSectionId_when_evaluatingForReading() {
        UUID sectionId = UUID.randomUUID();

        assertThat(evaluator().evaluateForReading(node(sectionId), student, context(true, 1)).courseSectionId())
                .isEqualTo(sectionId);
        assertThat(evaluator().evaluateForReading(node(sectionId), student, context(false, 1)).courseSectionId())
                .isEqualTo(sectionId);
    }

    @Test
    @DisplayName("withChallengeParameters, withAiRoles and withAiAllowed keep course_section_id")
    void copies_should_keepCourseSectionId() {
        UUID sectionId = UUID.randomUUID();
        GateEvaluation allowed = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, true, cohort, false)
                .withCourseSectionId(sectionId);
        GateEvaluation blocked = GateEvaluation.blocked(GateReason.NO_LIVES, UUID.randomUUID(), AttemptType.NORMAL,
                true, cohort, false).withCourseSectionId(sectionId);

        for (GateEvaluation base : List.of(allowed, blocked)) {
            assertThat(base.withChallengeParameters(new ChallengeParameters(3, 45, null, false))
                    .courseSectionId()).isEqualTo(sectionId);
            assertThat(base.withAiRoles(List.of("TUTOR")).courseSectionId()).isEqualTo(sectionId);
            assertThat(base.withAiAllowed(true).courseSectionId()).isEqualTo(sectionId);
            assertThat(base.withChallengeParameters(null).withAiAllowed(true).withAiRoles(null)
                    .courseSectionId()).isEqualTo(sectionId);
        }
    }

    @Test
    @DisplayName("factories default course_section_id to null and the existing fields do not change")
    void factories_should_defaultToNull_withoutChangingExistingFields() throws Exception {
        UUID challengeId = UUID.randomUUID();

        JsonNode json = mapper.valueToTree(GateEvaluation.allowed(challengeId, AttemptType.NORMAL, true, cohort, false));

        assertThat(json.get("course_section_id").isNull()).isTrue();
        assertThat(json.get("challenge_id").asText()).isEqualTo(challengeId.toString());
        assertThat(json.get("attempt_type").asText()).isEqualTo("NORMAL");
        assertThat(json.get("is_mandatory").asBoolean()).isTrue();
        assertThat(json.get("course_cohort_id").asText()).isEqualTo(cohort.toString());
        assertThat(json.get("is_exam").asBoolean()).isFalse();
        assertThat(json.get("ai_allowed").asBoolean()).isFalse();
    }

    private GateEvaluator evaluator() {
        PrerequisiteService prerequisites = Mockito.mock(PrerequisiteService.class);
        SectionPrerequisiteService sectionPrerequisites = Mockito.mock(SectionPrerequisiteService.class);
        Mockito.when(prerequisites.isSatisfied(Mockito.any(), Mockito.any())).thenReturn(true);
        Mockito.when(sectionPrerequisites.isSatisfied(Mockito.any(), Mockito.any())).thenReturn(true);
        return new GateEvaluator(prerequisites, sectionPrerequisites);
    }

    private NodeEntity node(UUID courseSectionId) {
        RoadmapEntity roadmap = new RoadmapEntity();
        roadmap.setCourseCohortId(cohort);
        SectionEntity section = new SectionEntity();
        ReflectionTestUtils.setField(section, "id", UUID.randomUUID());
        section.setRoadmap(roadmap);
        section.setCourseSectionId(courseSectionId);
        NodeEntity node = new NodeEntity();
        ReflectionTestUtils.setField(node, "id", UUID.randomUUID());
        node.setSection(section);
        node.setLivesPolicy(LivesPolicy.STANDARD);
        return node;
    }

    private GateEvaluator.Context context(boolean enrolled, int freeLives) {
        return new GateEvaluator.Context(false, enrolled, () -> new StudentLives(cohort, student, freeLives, 0));
    }
}
