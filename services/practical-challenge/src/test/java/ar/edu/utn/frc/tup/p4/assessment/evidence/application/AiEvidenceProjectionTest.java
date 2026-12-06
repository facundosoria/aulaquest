package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceErasureRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.TimelinePreviewResponse;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Every AI evidence type of contract 08 is erasable and appears in the timeline and telemetry projections. */
class AiEvidenceProjectionTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    private final TimelineSummaryDerivation summary = new TimelineSummaryDerivation(MAPPER);
    private final TimelinePreviewDerivation preview = new TimelinePreviewDerivation(MAPPER);

    static Set<String> allTypes() {
        return AiEvidenceTypes.ALL_AI_TYPES;
    }

    @ParameterizedTest
    @MethodSource("allTypes")
    void everyAiTypeIsGroupedUnderAiInTelemetry(String type) {
        assertThat(TelemetrySeriesProjection.group(type)).isEqualTo("AI");
    }

    @ParameterizedTest
    @MethodSource("allTypes")
    void everyAiTypeHasADedicatedSummaryLine(String type) {
        String line = summary.summarize(type, "{\"interactionKey\":\"k\",\"state\":\"ANSWERED\",\"reason\":\"cap\","
                + "\"settingKey\":\"s\",\"toolName\":\"apply_patch\",\"path\":\"src/A.java\",\"via\":\"undo\"}");

        assertThat(line).isNotEqualTo(type).isNotBlank();
    }

    @ParameterizedTest
    @MethodSource("allTypes")
    void everyAiTypeSaysItsPayloadWasErased(String type) {
        assertThat(summary.summarize(type, "{\"erased\":true,\"erasureEventId\":\"" + java.util.UUID.randomUUID()
                + "\"}")).isEqualTo(type + " (payload erased)");
    }

    @Test
    void erasableTypesCoverEveryAiTypeInJavaAndInBothMigrations() throws Exception {
        Field field = EvidenceErasureRepository.class.getDeclaredField("ERASABLE_TYPES");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<String> erasable = (Set<String>) field.get(null);
        String phase2 = Files.readString(MIGRATIONS.resolve("V183__assessment_ai_evidence_erasure.sql"));
        String phase3 = Files.readString(MIGRATIONS.resolve("V185__assessment_agent_evidence_erasure.sql"));

        assertThat(erasable).containsAll(AiEvidenceTypes.ALL_AI_TYPES);
        for (String type : AiEvidenceTypes.ALL_AI_TYPES) {
            assertThat(phase3).as("V185 lists " + type).contains("'" + type + "'");
        }
        assertThat(phase2).contains("'AI_POLICY_DENIED'", "'IDE_AI_SETTINGS_CHANGED'")
                .doesNotContain("'AI_TOOL_CALL'");
        assertThat(erasable).contains("EDITOR_PASTE", "FILE_CHANGED");
    }

    @Test
    void aToolCallPreviewNamesTheFileAndTheToolButNotWhetherItWasAllowed() {
        TimelinePreview result = preview.preview("AI_TOOL_CALL",
                "{\"toolName\":\"apply_patch\",\"path\":\"src/A.java\",\"linesAdded\":4,\"linesRemoved\":1,"
                        + "\"allowed\":false}");

        assertThat(result.subject()).isEqualTo("src/A.java");
        assertThat(result.detail()).isEqualTo("apply_patch");
        assertThat(result.addedLines()).isEqualTo(4);
        // `applied` is the paste the agent applied; an allowed or denied call applies nothing by itself.
        assertThat(result.applied()).isNull();
    }

    @Test
    void anAgentEditAndItsRevertAndADenialAndASettingPreviewTheirSubject() {
        assertThat(preview.preview("AGENT_EDIT_APPLIED", "{\"path\":\"src/A.java\"}").detail())
                .isEqualTo("AGENT_APPLIED");
        TimelinePreview reverted = preview.preview("AGENT_EDIT_REVERTED",
                "{\"path\":\"src/A.java\",\"via\":\"undo\",\"linesRemoved\":4}");
        assertThat(reverted.detail()).isEqualTo("undo");
        assertThat(reverted.removedLines()).isEqualTo(4);
        assertThat(preview.preview("AI_POLICY_DENIED", "{\"reason\":\"TOOL_NOT_ALLOWED\",\"toolName\":\"run\"}")
                .detail()).isEqualTo("TOOL_NOT_ALLOWED");
        assertThat(preview.preview("IDE_AI_SETTINGS_CHANGED", "{\"settingKey\":\"chat.agent.enabled\","
                + "\"scope\":\"user\"}").subject()).isEqualTo("chat.agent.enabled");
    }

    @Test
    void aRunStartedExposesWhoLaunchedItOnlyWhenTheClientSaysSo() {
        TimelinePreview launched = preview.preview("RUN_STARTED",
                "{\"command\":\"tpi-run test\",\"kind\":\"TEST\",\"launchedBy\":\"AGENT\"}");
        TimelinePreview plain = preview.preview("RUN_STARTED", "{\"command\":\"tpi-run test\",\"kind\":\"TEST\"}");

        assertThat(launched.launchedBy()).isEqualTo("AGENT");
        assertThat(TimelinePreviewResponse.from(launched).launchedBy()).isEqualTo("AGENT");
        assertThat(plain.launchedBy()).isNull();
        assertThat(summary.summarize("RUN_STARTED", "{\"kind\":\"TEST\",\"launchedBy\":\"STUDENT\"}"))
                .isEqualTo("Run started TEST by student");
        assertThat(TimelinePreviewResponse.from(plain).launchedBy()).isNull();
    }

    @Test
    void anAiRequestOfAContinuationStepCarriesItsTurnAndTheFlag() {
        TimelinePreview step = preview.preview("AI_REQUEST", "{\"turnId\":\"turn-1\",\"continuation\":true}");
        TimelinePreview question = preview.preview("AI_REQUEST", "{\"turnId\":\"turn-1\",\"continuation\":false}");
        TimelinePreview tutor = preview.preview("AI_REQUEST", "{\"client\":\"tutor-extension\"}");
        TimelinePreview other = preview.preview("RUN_STARTED", "{\"command\":\"ls\",\"turnId\":\"turn-1\"}");

        assertThat(step.turnId()).isEqualTo("turn-1");
        assertThat(step.continuation()).isTrue();
        assertThat(TimelinePreviewResponse.from(step).turnId()).isEqualTo("turn-1");
        assertThat(TimelinePreviewResponse.from(step).continuation()).isTrue();
        assertThat(question.continuation()).isFalse();
        assertThat(tutor.turnId()).isNull();
        assertThat(tutor.continuation()).isFalse();
        assertThat(other.turnId()).isNull();
        assertThat(other.continuation()).isNull();
        assertThat(preview.preview("AI_TOOL_CALL", "{\"turnId\":\"turn-1\",\"toolName\":\"run\"}").turnId())
                .isEqualTo("turn-1");
    }

    @Test
    void theSummaryMentionsTheDeniedToolAndTheDiscardedCall() {
        assertThat(summary.summarize("AI_POLICY_DENIED", "{\"reason\":\"TOOL_NOT_ALLOWED\",\"toolName\":\"run\"}"))
                .isEqualTo("AI policy denied (TOOL_NOT_ALLOWED) run");
        assertThat(summary.summarize("AI_TOOL_CALL",
                "{\"toolName\":\"apply_patch\",\"path\":\"a\",\"allowed\":false}")).endsWith("(discarded)");
        assertThat(summary.summarize("AI_TURN_FINISHED", "{\"reason\":\"cap\",\"steps\":6}"))
                .isEqualTo("AI turn finished (cap, 6 steps)");
    }
}
