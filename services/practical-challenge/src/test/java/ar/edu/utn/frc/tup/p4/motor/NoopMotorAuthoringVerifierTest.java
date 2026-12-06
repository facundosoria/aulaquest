package ar.edu.utn.frc.tup.p4.motor;

import ar.edu.utn.frc.tup.p4.enums.Difficulty;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

class NoopMotorAuthoringVerifierTest {

    @Test
    void neverThrowsAndDoesNothing() {
        NoopMotorAuthoringVerifier verifier = new NoopMotorAuthoringVerifier();

        assertThatCode(() -> verifier.verify("challenge-1",
                java.util.UUID.randomUUID(), "Add two numbers", Difficulty.BASIC))
                .doesNotThrowAnyException();
    }
}
