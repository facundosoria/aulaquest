package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PairingCodeGeneratorTest {

    private final PairingCodeGenerator generator = new PairingCodeGenerator();

    @Test
    void generatesEightSymbolsOfTheAlphabet() {
        for (int i = 0; i < 200; i++) {
            String code = generator.generate();

            assertThat(code).hasSize(PairingCodeFormat.CODE_LENGTH);
            assertThat(PairingCodeFormat.normalize(code)).contains(code);
        }
    }

    @Test
    void doesNotRepeatCodes() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            codes.add(generator.generate());
        }

        assertThat(codes).hasSize(1000);
    }
}
