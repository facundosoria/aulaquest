package ar.edu.utn.frc.tup.p4.parameters;

import ar.edu.utn.frc.tup.p4.events.kafka.DeclaredParameter;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Single place with the dynamic parameters this service declares to the Backoffice. Organization-owned values
 * are supplied by Backoffice; declared capability values are metadata only and never become local runtime
 * fallbacks.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class ParameterCatalog {

    /** Owner of every key of this catalog, also the Kafka key of the declaration event. */
    public static final String OWNER_MICROSERVICE = "T05_PRACTICES";

    /** Prefix every key of this service must start with. */
    public static final String KEY_PREFIX = "t05.";

    /** Raised by hand every time the list built by {@link #toDeclaredParameters()} changes. */
    public static final int CATALOG_VERSION = 2;

    /** Longest written answer a blank of an inline challenge accepts. */
    public static final String MAX_WRITTEN_ANSWER_KEY = "t05.inline.max_written_answer";
    /** Initial capability value shown by Backoffice; never used as a runtime fallback. */
    public static final int MAX_WRITTEN_ANSWER_DEFAULT = 500;
    /** Smallest value accepted for {@link #MAX_WRITTEN_ANSWER_KEY}. */
    public static final int MAX_WRITTEN_ANSWER_MIN = 50;
    /** Largest value accepted for {@link #MAX_WRITTEN_ANSWER_KEY}. */
    public static final int MAX_WRITTEN_ANSWER_MAX = 5000;

    /** Time under which a test case counts as fast in the performance dimension. Declared, not read yet. */
    public static final String PERFORMANCE_FAST_MS_KEY = "t05.engine.performance_fast_ms";
    /** Initial capability value shown by Backoffice; never used as a runtime fallback. */
    public static final int PERFORMANCE_FAST_MS_DEFAULT = 200;
    /** Smallest value accepted for {@link #PERFORMANCE_FAST_MS_KEY}. */
    public static final int PERFORMANCE_FAST_MS_MIN = 50;
    /** Largest value accepted for {@link #PERFORMANCE_FAST_MS_KEY}. */
    public static final int PERFORMANCE_FAST_MS_MAX = 2000;

    /**
     * Builds the complete list declared on every startup.
     * @return the parameters, in a stable order
     */
    public List<DeclaredParameter> toDeclaredParameters() {
        return List.of(
                new DeclaredParameter(MAX_WRITTEN_ANSWER_KEY,
                        "Largo máximo de una respuesta escrita",
                        "Cantidad máxima de caracteres que acepta un espacio en blanco de respuesta libre en un "
                                + "desafío inline. Subirlo permite respuestas más largas; bajarlo las acorta.",
                        "SYSTEM", "ORGANIZATION", "INTEGER", MAX_WRITTEN_ANSWER_DEFAULT,
                        Map.of("min", MAX_WRITTEN_ANSWER_MIN, "max", MAX_WRITTEN_ANSWER_MAX), "READY"),
                new DeclaredParameter(PERFORMANCE_FAST_MS_KEY,
                        "Tiempo de caso considerado rápido",
                        "Tiempo de ejecución, en milisegundos, hasta el cual un caso de prueba cuenta como rápido "
                                + "en la dimensión de rendimiento. Todavía no se lee.",
                        "SYSTEM", "ORGANIZATION", "INTEGER", PERFORMANCE_FAST_MS_DEFAULT,
                        Map.of("min", PERFORMANCE_FAST_MS_MIN, "max", PERFORMANCE_FAST_MS_MAX), "PLANNED"));
    }
}
