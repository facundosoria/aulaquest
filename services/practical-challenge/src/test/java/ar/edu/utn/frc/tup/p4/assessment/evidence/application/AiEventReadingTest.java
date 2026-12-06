package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared rules for reading the AI events of any format. */
class AiEventReadingTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void onlyAStudentRequestWithTextIsAStudentRequest() {
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{\"message\":\"hi\"}"))).isTrue();
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{\"message\":\"hi\",\"initiator\":\"STUDENT\"}")))
                .isTrue();
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{\"message\":\"hi\",\"initiator\":\"AGENT\"}")))
                .isFalse();
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{\"message\":\"hi\",\"continuation\":true}")))
                .isFalse();
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{\"message\":\" \"}"))).isFalse();
        assertThat(AiEventReading.isStudentRequest(MAPPER.readTree("{}"))).isFalse();
    }

    @Test
    void theToolKindComesFromTheEventOrFromTheToolName() {
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{\"toolName\":\"read_file\"}"))).isEqualTo("READ");
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{\"toolName\":\"list_dir\"}"))).isEqualTo("LIST");
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{\"toolName\":\"apply_patch\"}"))).isEqualTo("EDIT");
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{\"toolName\":\"search\"}"))).isEqualTo("OTHER");
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{\"toolName\":\"search\",\"kind\":\"LIST\"}")))
                .isEqualTo("LIST");
        assertThat(AiEventReading.toolKind(MAPPER.readTree("{}"))).isEqualTo("OTHER");
    }

    @Test
    void theQuestionDropsTheEditorBlockOfAnOldEvent() {
        String old = "{\"message\":\"[Active file in the editor: a.cs, line 2]\\n```\\nx\\n```\\nlevanta el backend\"}";

        assertThat(AiEventReading.questionOf(MAPPER.readTree(old))).isEqualTo("levanta el backend");
        assertThat(AiEventReading.questionOf(MAPPER.readTree("{\"message\":\"[1,2,3] no ordena\"}")))
                .isEqualTo("[1,2,3] no ordena");
        assertThat(AiEventReading.questionOf(MAPPER.readTree("{}"))).isEmpty();
        assertThat(AiEventReading.hasEditorContext(MAPPER.readTree(old))).isTrue();
        assertThat(AiEventReading.hasEditorContext(MAPPER.readTree("{\"editorContext\":{}}"))).isTrue();
        assertThat(AiEventReading.hasEditorContext(MAPPER.readTree("{\"message\":\"hi\"}"))).isFalse();
    }
}
