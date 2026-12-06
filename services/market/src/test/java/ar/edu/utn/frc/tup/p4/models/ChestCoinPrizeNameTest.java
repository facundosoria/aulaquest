package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestCoinPrizeName: name of a coins prize, built from its amount (DEC-031)")
class ChestCoinPrizeNameTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
        "1 | 1 moneda",
        "2 | 2 monedas",
        "150 | 150 monedas",
        "1500 | 1.500 monedas",
        "999999 | 999.999 monedas"
    })
    void of_should_groupThousands_andUseTheSingularForOne(int amount, String expected) {
        assertThat(ChestCoinPrizeName.of(amount)).isEqualTo(expected);
    }
}
