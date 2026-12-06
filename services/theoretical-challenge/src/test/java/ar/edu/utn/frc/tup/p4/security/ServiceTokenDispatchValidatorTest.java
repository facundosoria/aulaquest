package ar.edu.utn.frc.tup.p4.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU16 - CI-77: seleccionar el adaptador de despacho según el perfil y el contrato del gateway. */
class ServiceTokenDispatchValidatorTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ServiceTokenDispatchValidator.class, DispatchSignatureValidatorStub.class);

    @Test
    @DisplayName("HU16 - CI-77: prod acepta argumentos nulos y no exige una firma adicional")
    void productionAcceptsNullDispatchArgumentsWithoutAnAdditionalSignature() {
        runner.withPropertyValues("spring.profiles.active=prod").run(context -> {
            final DispatchSignatureValidator validator = context.getBean(DispatchSignatureValidator.class);
            assertEquals(ServiceTokenDispatchValidator.class, validator.getClass());
            assertTrue(context.getBeansOfType(DispatchSignatureValidatorStub.class).isEmpty());
            // El gateway valida el token y el controlador autoriza scope e identidad del servicio.
            // Este adaptador no exige otra firma: por contrato sus tres argumentos pueden ser nulos.
            assertDoesNotThrow(() -> validator.validate(null, null, null));
            assertDoesNotThrow(() -> validator.validate("ignored", "delivery", "hash"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "test"})
    @DisplayName("HU16 - CI-77: desarrollo y test seleccionan el stub de despacho")
    void developmentAndTestSelectStubAdapter(final String profile) {
        runner.withPropertyValues("spring.profiles.active=" + profile).run(context -> {
            final DispatchSignatureValidator validator = context.getBean(DispatchSignatureValidator.class);
            assertEquals(DispatchSignatureValidatorStub.class, validator.getClass());
            assertTrue(context.getBeansOfType(ServiceTokenDispatchValidator.class).isEmpty());
            assertDoesNotThrow(() -> validator.validate("stub-signature", "delivery", "hash"));
        });
    }
}
