package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestLimitReachedException: 422 with the limit and the period (US-12004 T03)")
class ChestLimitReachedExceptionTest {

    @Test
    void weeklyLimit_should_carryStatusCodeAndParams() {
        ChestLimitReachedException ex = new ChestLimitReachedException(7L, 2, ChestLimitPeriod.WEEK);

        assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(ex.getCode()).isEqualTo(MarketErrorCode.MARKET_CHEST_LIMIT_REACHED);
        assertThat(ex.getParams()).isEqualTo(Map.of("chestId", 7L, "maxPerStudent", 2, "period", "WEEK"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "2 | WEEK   | Ya llegaste al máximo de 2 compras por semana de este cofre. No se te cobró nada.",
        "1 | COHORT | Ya llegaste al máximo de 1 compra en la cursada de este cofre. No se te cobró nada.",
        "3 | DAY    | Ya llegaste al máximo de 3 compras por día de este cofre. No se te cobró nada.",
        "1 | DAY    | Ya llegaste al máximo de 1 compra por día de este cofre. No se te cobró nada."
    })
    void message_should_sayTheLimitAndThePeriod(int max, ChestLimitPeriod period, String message) {
        assertThat(new ChestLimitReachedException(5L, max, period).getMessage()).isEqualTo(message);
    }
}
