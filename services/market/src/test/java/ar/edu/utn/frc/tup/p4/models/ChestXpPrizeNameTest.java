package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ChestXpPrizeName: name of an XP prize, built from its amount (DEC-031)")
class ChestXpPrizeNameTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
        "1 | 1 XP",
        "150 | 150 XP",
        "1500 | 1.500 XP",
        "999999 | 999.999 XP"
    })
    void of_should_groupThousands(int amount, String expected) {
        assertThat(ChestXpPrizeName.of(amount)).isEqualTo(expected);
    }
}
