package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** HU23: rechazar pedidos sin destino u operación antes de contactar al gateway. */
class ServiceTokenGrantTest {
    @ParameterizedTest
    @CsvSource(value = {"NULL,read", "'',read", "'   ',read", "course-service,NULL", "course-service,''",
            "course-service,'   '"}, nullValues = "NULL")
    @DisplayName("HU23: audiencia y scope deben tener contenido")
    void rejectsMissingAudienceOrScope(final String audience, final String scope) {
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new ServiceTokenGrant(audience, scope));
        assertEquals("un token de servicio necesita audiencia y scope", failure.getMessage());
    }

    @Test
    @DisplayName("HU23: conservar audiencia y scope de un pedido válido")
    void keepsValidGrant() {
        final ServiceTokenGrant grant = new ServiceTokenGrant("course-service", "course.enrollment.read");
        assertEquals("course-service", grant.audience());
        assertEquals("course.enrollment.read", grant.scope());
    }
}
