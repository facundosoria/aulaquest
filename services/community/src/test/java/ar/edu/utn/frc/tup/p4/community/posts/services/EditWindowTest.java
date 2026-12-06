package ar.edu.utn.frc.tup.p4.community.posts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EditWindowTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    @DisplayName("Sin plazo configurado no hay limite ni fecha editable_until")
    void zeroMeansNoLimit() {
        final EditWindow window = new EditWindow(0, CLOCK);

        assertThat(window.editableUntil(NOW.minus(Duration.ofDays(400)))).isNull();
        assertThatCode(() -> window.requireOpen(NOW.minus(Duration.ofDays(400)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("editable_until es la fecha de creacion mas el plazo")
    void deadlineIsCreationPlusTheWindow() {
        final EditWindow window = new EditWindow(15, CLOCK);

        assertThat(window.editableUntil(NOW)).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("Dentro del plazo se puede editar, justo en el limite tambien")
    void withinTheWindowTheAuthorMayEdit() {
        final EditWindow window = new EditWindow(15, CLOCK);

        assertThatCode(() -> window.requireOpen(NOW.minus(Duration.ofMinutes(14)))).doesNotThrowAnyException();
        assertThatCode(() -> window.requireOpen(NOW.minus(Duration.ofMinutes(15)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Vencido el plazo responde 409 con el code estable y el plazo en params")
    void afterTheWindowItIsAConflict() {
        final EditWindow window = new EditWindow(15, CLOCK);

        assertThatThrownBy(() -> window.requireOpen(NOW.minus(Duration.ofMinutes(16))))
                .isInstanceOfSatisfying(CommunityException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.COMMUNITY_EDIT_WINDOW_EXPIRED);
                    assertThat(e.getParams()).containsEntry("minutes", 15L);
                });
    }
}
