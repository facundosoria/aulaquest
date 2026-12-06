package ar.edu.utn.frc.tup.p4.engine;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandboxModeGuardTest {

    @Test
    void theLocalModeFailsTheStartupInProd() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> new SandboxModeGuard(prod, "local"));

        assertTrue(failure.getMessage().contains("kafka"));
    }

    @Test
    void anUnknownModeAlsoFailsInProd() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertThrows(IllegalStateException.class, () -> new SandboxModeGuard(prod, null));
    }

    @Test
    void theKafkaModeIsAllowedInProd() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");

        assertDoesNotThrow(() -> new SandboxModeGuard(prod, "kafka"));
    }

    @Test
    void anyModeIsAllowedOutsideProd() {
        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");

        assertDoesNotThrow(() -> new SandboxModeGuard(dev, "local"));
        assertDoesNotThrow(() -> new SandboxModeGuard(dev, "kafka"));
    }
}
