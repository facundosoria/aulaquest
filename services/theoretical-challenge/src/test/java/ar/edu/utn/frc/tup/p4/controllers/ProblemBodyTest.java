package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - issue #93: el cuerpo {@code problem+json} se arma tambien cuando el error no sale de un pedido.
 */
class ProblemBodyTest {

    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · sin pedido en curso, instance es null y el resto del cuerpo se arma igual")
    void withoutRequestThereIsNoInstance() {
        RequestContextHolder.resetRequestAttributes();

        final ErrorApi body = ProblemBody.of(NOW, HttpStatus.CONFLICT, TheoryErrorCode.CONFLICT, "choque",
                Map.of("k", "v"), List.of());

        assertThat(body.getInstance()).isNull();
        assertThat(body.getType()).isEqualTo("about:blank");
        assertThat(body.getStatus()).isEqualTo(409);
        assertThat(body.getTitle()).isEqualTo("Conflict");
        assertThat(body.getCode()).isEqualTo("CONFLICT");
        assertThat(body.getMessage()).isEqualTo("choque");
        assertThat(body.getDetail()).isEqualTo("choque");
        assertThat(body.getParams()).containsEntry("k", "v");
        assertThat(body.getTimestamp()).isEqualTo("2026-10-19T12:00:00Z");
    }
}
