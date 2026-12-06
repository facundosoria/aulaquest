package ar.edu.utn.frc.tup.p4.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * CI-78: {@code hasRole('MS')} no alcanza, todo servicio lo tiene. Las rutas que solo
 * llama el motor exigen ademas que quien llama sea el motor.
 */
@Component
public class EngineCallerGuard {

    /** El serviceId con el que se registra el motor. */
    private final String engineServiceId;

    /**
     * Recibe el id esperado del motor.
     *
     * @param serviceId {@code app.correction.dispatcher-service-id}
     */
    public EngineCallerGuard(@Value("${app.correction.dispatcher-service-id}") final String serviceId) {
        this.engineServiceId = serviceId;
    }

    /**
     * Corta con 403 si quien llama no es el motor.
     *
     * @param caller el principal de servicio que armo el filtro de identidad
     */
    public void requireEngine(final GatewayPrincipal caller) {
        if (caller == null || !caller.isService() || !engineServiceId.equals(caller.id())) {
            throw new CallerDeniedException("solo el motor puede llamar a esta ruta (CI-78)");
        }
    }
}
