package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Startup validation of the outbound service client configuration. */
class ServiceClientPropertiesTest {

    @Test
    void acceptsAValidConfiguration() {
        assertDoesNotThrow(() -> new ServiceClientProperties("http://gateway:8080", "practical-challenge",
                "secret"));
    }

    @Test
    void rejectsABlankGatewayUrlOrClientId() {
        assertThrows(IllegalArgumentException.class, () -> new ServiceClientProperties("  ", "client", "s"));
        assertThrows(IllegalArgumentException.class, () -> new ServiceClientProperties("http://gw", null, "s"));
    }

    @Test
    void defaultsAnAbsentSecretToEmptySoLocalFakeModeStarts() {
        ServiceClientProperties properties = new ServiceClientProperties("http://gw", "client", null);

        assertEquals("", properties.clientSecret());
    }
}
