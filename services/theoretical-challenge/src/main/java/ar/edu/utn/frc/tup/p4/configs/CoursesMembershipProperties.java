package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HU23: donde y con que permiso se le pregunta al Tema 02 si un usuario pertenece a una cohorte.
 *
 * <p>El path, la audiencia y el scope son del contrato de Cursos, no nuestros: si lo cambian, se
 * cambia la configuracion y no el codigo. Los valores por defecto son los de {@code tpi-course}
 * ({@code develop}, {@code 25b876f}): {@code @PreAuthorize(... hasRole('MS') and
 * hasAuthority('course.enrollment.read'))}, y la audiencia {@code course-service} del catalogo de scopes.</p>
 *
 * @param path     el path detras del gateway, con {@value #COHORT_VARIABLE} en el lugar del id de la cohorte
 * @param audience el servicio destino del token
 * @param scope    la operacion del token
 */
@ConfigurationProperties(prefix = "app.clients.courses.membership")
public record CoursesMembershipProperties(String path, String audience, String scope) {

    /** La variable del path que se reemplaza por el id de la cohorte. */
    public static final String COHORT_VARIABLE = "{cohortId}";

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.courses.membership.";

    /**
     * Valida la configuracion.
     *
     * @param path     el path de la consulta
     * @param audience la audiencia del token
     * @param scope    el scope del token
     * @throws IllegalArgumentException si falta un valor o el path no tiene la variable de la cohorte
     */
    public CoursesMembershipProperties {
        if (path == null || !path.startsWith("/") || !path.contains(COHORT_VARIABLE)) {
            throw new IllegalArgumentException(PREFIX + "path tiene que empezar con / y contener " + COHORT_VARIABLE);
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "audience es obligatorio");
        }
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "scope es obligatorio");
        }
    }

    /**
     * El token que hace falta para la consulta.
     *
     * @return la audiencia y el scope
     */
    public ServiceTokenGrant grant() {
        return new ServiceTokenGrant(audience, scope);
    }
}
