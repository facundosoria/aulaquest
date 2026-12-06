package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class EditWindowExpiredErrorTest {

    @Test
    @DisplayName("El plazo vencido es un 409 con code estable y el plazo en params.minutes")
    void expiredWindowCarriesAStableCodeAndTheWindow() {
        final CommunityException error = CommunityException.editWindowExpired("El plazo para editar ya vencio", 15);

        assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(error.getType()).isEqualTo(ErrorTypes.EDIT_WINDOW_EXPIRED);
        assertThat(error.getCode()).isEqualTo(ErrorCode.COMMUNITY_EDIT_WINDOW_EXPIRED);
        assertThat(error.getParams()).isEqualTo(Map.of("minutes", 15L));
    }
}
