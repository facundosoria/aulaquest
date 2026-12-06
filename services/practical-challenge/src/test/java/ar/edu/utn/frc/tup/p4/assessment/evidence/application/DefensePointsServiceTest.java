package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.DefensePointsResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The oral defense points: at most four, ordered by reason, citing their events. */
class DefensePointsServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository events =
            mock(ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.class);
    private final FlagEvaluator flags = mock(FlagEvaluator.class);
    private final AssessmentEventPayloadService payloads = mock(AssessmentEventPayloadService.class);
    private final DefensePointsService service = new DefensePointsService(flags, payloads,
            new AgentEditCorrelationService(events, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(java.time.Duration.ofMinutes(5), java.time.Duration.ofSeconds(5), java.time.Duration.ofSeconds(10)), null, null, null),
                    JsonMapper.builder().build()));

    private static TimelineFlag flag(FlagCode code, long chars, String file, UUID... events) {
        return TimelineFlag.of(code, List.of(events), JsonNodeFactory.instance.objectNode().put("chars", chars)
                .put("file", file));
    }

    private void payload(UUID id, String json) {
        when(payloads.payload(UUID.fromString(ATTEMPT), id)).thenReturn(MAPPER.readTree(json));
    }

    @Test
    void picksAtMostFourPointsInTheOrderOfTheirReason() {
        UUID ai = UUID.randomUUID();
        UUID aiResponse = UUID.randomUUID();
        UUID sudden = UUID.randomUUID();
        UUID insertion = UUID.randomUUID();
        UUID bigPaste = UUID.randomUUID();
        UUID smallPaste = UUID.randomUUID();
        UUID ignored = UUID.randomUUID();
        when(flags.evaluate(ATTEMPT)).thenReturn(List.of(
                flag(FlagCode.EXTERNAL_PASTE, 600, "A.java", smallPaste),
                flag(FlagCode.EXTERNAL_PASTE, 2000, "A.java", bigPaste),
                flag(FlagCode.LARGE_INSERTION, 900, "B.java", insertion),
                flag(FlagCode.SUDDEN_COMPLETION, 800, "C.java", sudden),
                flag(FlagCode.PASTE_BURST_VS_AI, 1200, "D.java", aiResponse, ai),
                flag(FlagCode.UNEXPLAINED_GAP, 5, "E.java", ignored)));
        payload(ai, "{\"content\":\"line1\\nline2\"}");
        payload(sudden, "{\"op\":\"MODIFY\",\"diff\":\"-old\\n+new1\\n+new2\"}");
        payload(insertion, "{\"insertedChars\":900}");
        payload(bigPaste, "{\"content\":\"big\"}");

        DefensePointsResponse response = service.points(ATTEMPT);

        assertThat(response.points()).hasSize(4);
        assertThat(response.points()).extracting(DefensePointsResponse.Point::reasonCode).containsExactly(
                "PASTE_BURST_VS_AI", "SUDDEN_COMPLETION", "LARGE_INSERTION", "EXTERNAL_PASTE");
        assertThat(response.points().get(0).fragment()).isEqualTo("line1\nline2");
        assertThat(response.points().get(0).eventIds()).containsExactly(aiResponse.toString(), ai.toString());
        assertThat(response.points().get(1).fragment()).isEqualTo("new1\nnew2");
        assertThat(response.points().get(2).fragment()).isNull();
        assertThat(response.points().get(3).chars()).isEqualTo(2000);
        assertThat(response.points().get(3).file()).isEqualTo("A.java");
    }

    @Test
    void anErasedMissingOrBlankPayloadGivesAPointWithoutAFragment() {
        UUID erased = UUID.randomUUID();
        UUID missing = UUID.randomUUID();
        UUID blank = UUID.randomUUID();
        when(flags.evaluate(ATTEMPT)).thenReturn(List.of(flag(FlagCode.EXTERNAL_PASTE, 900, "A.java", erased),
                flag(FlagCode.EXTERNAL_PASTE, 800, "A.java", missing), flag(FlagCode.EXTERNAL_PASTE, 700, "", blank)));
        payload(erased, "{\"erased\":true,\"erasureEventId\":\"x\"}");
        when(payloads.payload(UUID.fromString(ATTEMPT), missing)).thenThrow(new EvidenceEventNotFoundException("x"));
        payload(blank, "{\"content\":\"  \"}");

        List<DefensePointsResponse.Point> points = service.points(ATTEMPT).points();

        assertThat(points).hasSize(3);
        assertThat(points).extracting(DefensePointsResponse.Point::fragment).containsOnlyNulls();
        assertThat(points.get(2).file()).isNull();
    }

    @Test
    void theSameEventNeverBecomesTwoPointsAndLongFragmentsAreCut() {
        UUID shared = UUID.randomUUID();
        when(flags.evaluate(ATTEMPT)).thenReturn(List.of(flag(FlagCode.SUDDEN_COMPLETION, 900, "A.java", shared),
                flag(FlagCode.EXTERNAL_PASTE, 900, "A.java", shared)));
        payload(shared, "{\"content\":\"" + "y".repeat(2000) + "\"}");

        List<DefensePointsResponse.Point> points = service.points(ATTEMPT).points();

        assertThat(points).hasSize(1);
        assertThat(points.get(0).fragment()).hasSize(800);
    }

    @Test
    void aLongTextKeepsOnlyItsFirstLines() {
        UUID id = UUID.randomUUID();
        when(flags.evaluate(ATTEMPT)).thenReturn(List.of(flag(FlagCode.EXTERNAL_PASTE, 900, "A.java", id)));
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 30; index++) {
            text.append("l").append(index).append("\\n");
        }
        payload(id, "{\"content\":\"" + text + "\"}");

        JsonNode fragment = MAPPER.valueToTree(service.points(ATTEMPT).points().get(0));

        assertThat(fragment.path("fragment").asString().lines().count()).isEqualTo(12);
        when(flags.evaluate(any())).thenReturn(List.of());
        assertThat(service.points(ATTEMPT).points()).isEmpty();
    }
}
