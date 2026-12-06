package ar.edu.utn.frc.tup.p4.shared.integration.administration;

import ar.edu.utn.frc.tup.p4.shared.events.DeclaredParameter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Authoritative dynamic parameter catalog declared by {@code T03_CHALLENGES}
 * to Backoffice (issue #360).
 *
 * <p>Provides both the snapshot published in {@code PARAMETER_CATALOG_DECLARED}
 * and the factory defaults used at runtime when no dynamic value is cached.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class ParameterCatalog {

    /** Owning microservice identifier and Kafka message key for the catalog event. */
    public static final String OWNER_MICROSERVICE = "T03_CHALLENGES";

    /** Required prefix for every dynamic parameter declared by T03. */
    public static final String KEY_PREFIX = "t03.";

    /** Monotonically increasing catalog version; increment whenever the list changes. */
    public static final int CATALOG_VERSION = 2;

    /** Practical correction timeout window in hours. */
    public static final String PRACTICAL_DEADLINE_HOURS_KEY = "t03.correction.practical_deadline_hours";
    /** Default practical correction timeout window in hours. */
    public static final int PRACTICAL_DEADLINE_HOURS_DEFAULT = 24;

    /** Theoretical correction timeout window in hours. */
    public static final String THEORETICAL_DEADLINE_HOURS_KEY = "t03.correction.theoretical_deadline_hours";
    /** Default theoretical correction timeout window in hours. */
    public static final int THEORETICAL_DEADLINE_HOURS_DEFAULT = 72;

    /** Manual instructor grading timeout window in hours. */
    public static final String MANUAL_DEADLINE_HOURS_KEY = "t03.correction.manual_deadline_hours";
    /** Default manual instructor grading timeout window in hours (7 days). */
    public static final int MANUAL_DEADLINE_HOURS_DEFAULT = 168;

    /** Inactivity timeout window in hours before a late started attempt is closed as abandoned. */
    public static final String ABANDONED_DEADLINE_HOURS_KEY = "t03.attempts.abandoned_deadline_hours";
    /** Default inactivity timeout window in hours (2 days). */
    public static final int ABANDONED_DEADLINE_HOURS_DEFAULT = 48;

    /** Whether the cohort applies the retry XP penalty. */
    public static final String XP_PENALTY_ENABLED_KEY = "t03.xp_penalty.enabled";
    /** Percent of challenge XP removed per earlier failed attempt. */
    public static final String XP_PENALTY_PER_RETRY_KEY = "t03.xp_penalty.per_retry_percent";
    /** Percent of challenge XP removed per confirmed lost life. */
    public static final String XP_PENALTY_PER_LIFE_LOST_KEY = "t03.xp_penalty.per_life_lost_percent";
    /** Percent of challenge XP removed per recovery the series required. */
    public static final String XP_PENALTY_PER_RECOVERY_KEY = "t03.xp_penalty.per_recovery_percent";
    /** Top of the total retry XP penalty. */
    public static final String XP_PENALTY_MAX_KEY = "t03.xp_penalty.max_percent";
    /** Retry XP penalty keys, in declaration order. */
    public static final List<String> XP_PENALTY_KEYS = List.of(XP_PENALTY_ENABLED_KEY, XP_PENALTY_PER_RETRY_KEY,
            XP_PENALTY_PER_LIFE_LOST_KEY, XP_PENALTY_PER_RECOVERY_KEY, XP_PENALTY_MAX_KEY);
    /** Default per-retry penalty percent. */
    public static final int XP_PENALTY_PER_RETRY_DEFAULT = 10;
    /** Default per-life-lost penalty percent. */
    public static final int XP_PENALTY_PER_LIFE_LOST_DEFAULT = 15;
    /** Default per-recovery penalty percent. */
    public static final int XP_PENALTY_PER_RECOVERY_DEFAULT = 20;
    /** Default top of the total penalty percent. */
    public static final int XP_PENALTY_MAX_DEFAULT = 70;
    /** Largest percentage a penalty key accepts. */
    public static final int MAX_PERCENT = 100;

    /** Minimum allowed hours for deadline parameters. */
    public static final int MIN_DEADLINE_HOURS = 1;
    /** Maximum allowed hours for deadline parameters (30 days). */
    public static final int MAX_DEADLINE_HOURS = 720;

    /** Parameter scope for global platform parameters. */
    private static final String SYSTEM_TYPE = "SYSTEM";
    /** Parameter scope resolved per course cohort by Courses. */
    private static final String COURSE_TYPE = "COURSE";
    /** Parameter value data type for boolean parameters. */
    private static final String BOOLEAN_TYPE = "BOOLEAN";
    /** Parameter value data type for integer parameters. */
    private static final String INTEGER_TYPE = "INTEGER";
    /** Parameter readiness state indicating active runtime consumption. */
    private static final String READY = "READY";

    /**
     * Returns the complete immutable list of dynamic parameters declared by the engine.
     *
     * @return declared parameter definitions
     */
    public List<DeclaredParameter> toDeclaredParameters() {
        Map<String, Object> hoursRules = integerRange(MIN_DEADLINE_HOURS, MAX_DEADLINE_HOURS);
        return List.of(
                new DeclaredParameter(
                        PRACTICAL_DEADLINE_HOURS_KEY,
                        "Plazo de corrección práctica (horas)",
                        "Horas máximas de espera para la corrección automática de un intento práctico antes de vencerlo.",
                        SYSTEM_TYPE,
                        INTEGER_TYPE,
                        PRACTICAL_DEADLINE_HOURS_DEFAULT,
                        hoursRules,
                        READY),
                new DeclaredParameter(
                        THEORETICAL_DEADLINE_HOURS_KEY,
                        "Plazo de corrección teórica (horas)",
                        "Horas máximas de espera para la corrección de un intento teórico antes de reconciliar o vencerlo.",
                        SYSTEM_TYPE,
                        INTEGER_TYPE,
                        THEORETICAL_DEADLINE_HOURS_DEFAULT,
                        hoursRules,
                        READY),
                new DeclaredParameter(
                        MANUAL_DEADLINE_HOURS_KEY,
                        "Plazo de corrección manual docente (horas)",
                        "Horas máximas de espera para la calificación manual docente cuando el vencimiento manual está activo.",
                        SYSTEM_TYPE,
                        INTEGER_TYPE,
                        MANUAL_DEADLINE_HOURS_DEFAULT,
                        hoursRules,
                        READY),
                new DeclaredParameter(
                        ABANDONED_DEADLINE_HOURS_KEY,
                        "Plazo de abandono en entrega tardía (horas)",
                        "Horas de inactividad tras vencer el tiempo límite en política MARK_LATE antes de cerrar por abandono.",
                        SYSTEM_TYPE,
                        INTEGER_TYPE,
                        ABANDONED_DEADLINE_HOURS_DEFAULT,
                        hoursRules,
                        READY),
                new DeclaredParameter(
                        XP_PENALTY_ENABLED_KEY,
                        "Penalización de XP por reintentos",
                        "Aplica la reducción de la XP de un desafío por los intentos fallidos, las vidas perdidas"
                                + " y las recuperaciones previas de la misma serie. Apagada, el curso no descuenta"
                                + " nada por reintentos.",
                        COURSE_TYPE,
                        BOOLEAN_TYPE,
                        true,
                        null,
                        READY),
                penaltyPercent(XP_PENALTY_PER_RETRY_KEY, "Penalización por intento fallido (%)",
                        "Porcentaje de la XP del desafío que se descuenta por cada intento fallido previo.",
                        XP_PENALTY_PER_RETRY_DEFAULT),
                penaltyPercent(XP_PENALTY_PER_LIFE_LOST_KEY, "Penalización por vida perdida (%)",
                        "Porcentaje adicional que se descuenta por cada vida perdida confirmada en la serie.",
                        XP_PENALTY_PER_LIFE_LOST_DEFAULT),
                penaltyPercent(XP_PENALTY_PER_RECOVERY_KEY, "Penalización por recuperación (%)",
                        "Porcentaje adicional que se descuenta por cada desafío de recuperación que la serie hizo"
                                + " necesario.",
                        XP_PENALTY_PER_RECOVERY_DEFAULT),
                penaltyPercent(XP_PENALTY_MAX_KEY, "Penalización máxima (%)",
                        "Tope del porcentaje total descontado por reintentos, vidas y recuperaciones.",
                        XP_PENALTY_MAX_DEFAULT));
    }

    private static DeclaredParameter penaltyPercent(String key, String name, String description, int defaultValue) {
        return new DeclaredParameter(key, name, description, COURSE_TYPE, INTEGER_TYPE, defaultValue,
                integerRange(0, MAX_PERCENT), READY);
    }

    private static Map<String, Object> integerRange(int min, int max) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("min", min);
        rules.put("max", max);
        return Map.copyOf(rules);
    }
}
