package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** HU23: el diagnóstico del token privado en caché no revela credenciales. */
class ServiceTokenCachedTokenTest {

    @Test
    @DisplayName("HU23: CachedToken oculta el valor y conserva el vencimiento en su diagnóstico")
    void cachedTokenDiagnosticsRedactCredentials() throws ReflectiveOperationException {
        final String secret = "secret-jwt-for-test";
        final Instant expiresAt = Instant.parse("2026-10-17T12:00:00Z");
        // Construir el record privado directamente evita depender del mapa interno del cliente.
        final Class<?> tokenClass = Class.forName(ServiceTokenClient.class.getName() + "$CachedToken");
        final Constructor<?> constructor = tokenClass.getDeclaredConstructor(String.class, Instant.class);
        constructor.setAccessible(true);
        final Object token = constructor.newInstance(secret, expiresAt);

        final String diagnostic = token.toString();

        assertFalse(diagnostic.contains(secret));
        assertEquals("CachedToken[value=****, expiresAt=" + expiresAt + "]", diagnostic);
    }
}
