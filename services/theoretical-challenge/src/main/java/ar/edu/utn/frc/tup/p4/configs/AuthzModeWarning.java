package ar.edu.utn.frc.tup.p4.configs;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * SEC-06 - Avisa al arrancar en prod con {@code authz.mode=off}.
 *
 * <p>Con {@code off} los permisos los decide {@code X-User-Roles}, un header que solo es confiable si el pedido paso
 * por el gateway (SEC-01). El default sigue en {@code off} porque el starter no arranca en {@code shadow} ni en
 * {@code on} sin {@code USERS_AUTHZ_BASE_URL} (HU112), y forzarlo romperia cada despliegue cuyo compose todavia no la
 * inyecta. El aviso hace visible esa deuda en cada arranque hasta que se pase a {@code shadow}.</p>
 */
@Slf4j
@Component
@Profile("prod")
public class AuthzModeWarning {

    /** El modo que deja la decision en el header de roles. */
    static final String OFF = "off";

    /** El modo efectivo. */
    private final String mode;

    /**
     * Recibe el modo.
     *
     * @param authzMode {@code authz.mode}
     */
    public AuthzModeWarning(@Value("${authz.mode:off}") final String authzMode) {
        this.mode = authzMode;
    }

    /**
     * Escribe el aviso una vez, cuando el servicio ya esta listo.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warnIfRolesDecide() {
        // void a proposito: lo que devuelve un @EventListener se publica como un evento nuevo.
        if (rolesDecide()) {
            log.warn("[SEC-06] authz.mode=off en prod: los permisos los decide X-User-Roles, que solo vale si el "
                    + "pedido paso por el gateway. Pasar a AUTHZ_MODE=shadow cuando el compose inyecte "
                    + "USERS_AUTHZ_BASE_URL.");
        }
    }

    /**
     * Si el modo deja la decision en el header de roles.
     *
     * @return {@code true} con {@code off}, sin importar mayusculas ni espacios
     */
    boolean rolesDecide() {
        return OFF.equals(mode.trim().toLowerCase(Locale.ROOT));
    }
}
