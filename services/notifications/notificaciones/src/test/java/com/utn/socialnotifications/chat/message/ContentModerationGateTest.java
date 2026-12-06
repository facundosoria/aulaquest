package com.utn.socialnotifications.chat.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Text outside a message (poll options, titles) passes moderation or is refused with a reason. */
class ContentModerationGateTest {

    private final ModerationPort moderation = mock(ModerationPort.class);
    private final ContentModerationGate gate = new ContentModerationGate(moderation);
    private final UUID probe = UUID.randomUUID();

    @Test
    void approvedTextPasses() {
        when(moderation.moderate(eq(probe), eq("hola"), any())).thenReturn(ModerationVerdict.PASS);

        assertThat(gate.evaluate(probe, "hola")).isEqualTo(ModerationVerdict.PASS);
        assertDoesNotThrow(() -> gate.requireApproved(probe, "hola"));
    }

    @Test
    void blockedTextIsRefused() {
        when(moderation.moderate(eq(probe), eq("insulto"), any())).thenReturn(ModerationVerdict.BLOCKED);

        assertThat(assertThrows(ContentModerationRejectedException.class,
                () -> gate.requireApproved(probe, "insulto")).getMessage()).contains("bloqueado");
    }

    @Test
    void textModerationCouldNotJudgeIsRefusedToo() {
        when(moderation.moderate(eq(probe), eq("dudoso"), any())).thenReturn(ModerationVerdict.DEFERRED);

        assertThat(assertThrows(ContentModerationRejectedException.class,
                () -> gate.requireApproved(probe, "dudoso")).getMessage()).contains("intente nuevamente");
    }
}
