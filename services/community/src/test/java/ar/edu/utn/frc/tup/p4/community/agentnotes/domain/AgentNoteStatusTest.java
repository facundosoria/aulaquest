package ar.edu.utn.frc.tup.p4.community.agentnotes.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AgentNoteStatusTest {

    @ParameterizedTest
    @CsvSource({
        "ANSWERED, READY",
        "NO_SOURCE, READY",
        "BLOCKED, BLOCKED",
        "DISCARDED, DISCARDED",
        "QUOTA_EXCEEDED, LIMITED",
        "LOOP_SUSPECTED, LIMITED",
        "FAILED, FAILED"
    })
    @DisplayName("Cada status de AGENT_MENTION_RESOLVED lleva la nota a su estado")
    void mapsEveryResolutionStatus(final String resolution, final AgentNoteStatus expected) {
        assertThat(AgentNoteStatus.fromResolution(resolution)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Un status desconocido o nulo es un payload invalido")
    void rejectsUnknownStatus() {
        assertThatThrownBy(() -> AgentNoteStatus.fromResolution("ANSWERED_LATER"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentNoteStatus.fromResolution(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Solo READY conserva el texto y las fuentes")
    void onlyReadyKeepsTheReply() {
        assertThat(AgentNoteStatus.READY.keepsReply()).isTrue();
        assertThat(AgentNoteStatus.BLOCKED.keepsReply()).isFalse();
        assertThat(AgentNoteStatus.LIMITED.keepsReply()).isFalse();
    }

    @Test
    @DisplayName("Cada disparador manda su context_type")
    void triggerContextTypes() {
        assertThat(AgentNoteTrigger.POST.contextType()).isEqualTo("FORUM_POST");
        assertThat(AgentNoteTrigger.ANSWER.contextType()).isEqualTo("FORUM_ANSWER");
        assertThat(AgentNoteTrigger.COMMENT.contextType()).isEqualTo("FORUM_COMMENT");
    }
}
