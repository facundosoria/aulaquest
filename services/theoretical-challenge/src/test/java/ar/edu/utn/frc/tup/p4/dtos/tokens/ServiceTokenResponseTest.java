package ar.edu.utn.frc.tup.p4.dtos.tokens;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU23: los diagnósticos de una respuesta nunca revelan el token. */
class ServiceTokenResponseTest {
    @Test
    @DisplayName("HU23: ocultar el token al imprimir una respuesta sin perder tipo ni vencimiento")
    void redactsTokenFromDiagnostics() {
        final String diagnostic = new ServiceTokenResponse("secret-jwt-for-test", "Bearer", 300).toString();
        assertFalse(diagnostic.contains("secret-jwt-for-test"));
        assertTrue(diagnostic.contains("accessToken=****"));
        assertTrue(diagnostic.contains("tokenType=Bearer"));
        assertTrue(diagnostic.contains("expiresIn=300"));
    }
}
