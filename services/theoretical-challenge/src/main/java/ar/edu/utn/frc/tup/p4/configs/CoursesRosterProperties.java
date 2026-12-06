package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Etapa 1 de la audiencia: donde se leen los alumnos y los grupos de una cohorte en Cursos, y cuanto se recuerdan.
 *
 * <p>El token es el de la pertenencia: {@link CoursesMembershipProperties}, scope {@code course.enrollment.read}.
 * Los paths son del contrato de Cursos: si cambian, se cambia la configuracion y no el codigo.</p>
 *
 * @param participantsPath el path de los participantes, con {@code {cohortId}}
 * @param groupsPath       el path de los grupos, con {@code {cohortId}}
 * @param cacheTtl         cuanto se recuerda el roster de una cohorte antes de volver a pedirlo a Cursos
 */
@ConfigurationProperties(prefix = "app.clients.courses.roster")
public record CoursesRosterProperties(String participantsPath, String groupsPath, Duration cacheTtl) {

    /** La variable del path que se reemplaza por el id de la cohorte. */
    private static final String COHORT_VARIABLE = "{cohortId}";

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.courses.roster.";

    /**
     * Valida la configuracion.
     *
     * @param participantsPath el path de los participantes
     * @param groupsPath       el path de los grupos
     * @param cacheTtl         el tiempo de vida de la cache, no negativo
     * @throws IllegalArgumentException si falta un valor, un path no empieza con / o no tiene la variable de la cohorte
     */
    public CoursesRosterProperties {
        requirePath(participantsPath, "participants-path");
        requirePath(groupsPath, "groups-path");
        if (cacheTtl == null || cacheTtl.isNegative()) {
            throw new IllegalArgumentException(PREFIX + "cache-ttl es obligatorio y no puede ser negativo");
        }
    }

    private static void requirePath(final String path, final String name) {
        if (path == null || !path.startsWith("/") || !path.contains(COHORT_VARIABLE)) {
            throw new IllegalArgumentException(PREFIX + name + " tiene que empezar con / y contener " + COHORT_VARIABLE);
        }
    }
}
