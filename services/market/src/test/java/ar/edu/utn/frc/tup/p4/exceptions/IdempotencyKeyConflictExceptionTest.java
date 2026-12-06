package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("IdempotencyKeyConflictException: detail names the conflicting operation")
class IdempotencyKeyConflictExceptionTest {

    @Test
    @DisplayName("Purchase conflict keeps its original detail")
    void purchaseConflictKeepsItsText() {
        IdempotencyKeyConflictException ex = new IdempotencyKeyConflictException("k1");

        assertThat(ex).hasMessage("La clave de idempotencia 'k1' ya fue utilizada para una compra distinta.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_IDEMPOTENCY_KEY_CONFLICT);
        assertThat(ex.getParams()).isEmpty();
    }

    @Test
    @DisplayName("Contribution conflict names the contribution with the same status and code")
    void contributionConflictNamesTheOperation() {
        IdempotencyKeyConflictException ex = new IdempotencyKeyConflictException("k1", "un aporte distinto");

        assertThat(ex).hasMessage("La clave de idempotencia 'k1' ya fue utilizada para un aporte distinto.");
        assertThat(ex.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_IDEMPOTENCY_KEY_CONFLICT);
        assertThat(ex.getParams()).isEmpty();
    }
}
