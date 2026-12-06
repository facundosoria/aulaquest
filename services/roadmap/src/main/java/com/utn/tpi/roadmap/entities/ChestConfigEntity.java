package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code chest_config}: configuración del cofre de recompensas para una cohorte.
 * Una por cohorte y por organización.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "chest_config")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChestConfigEntity extends BaseEntity {

    /** Maximum minute remainder. */
    public static final int MAX_MINUTE_REMAINDER = 59;

    /** Default reward coins when none is configured. */
    public static final int DEFAULT_REWARD_COINS = 2;

    /** Maximum configurable reward matching Accounting's default limit. */
    public static final int MAX_REWARD_COINS = 100000;

    /** Default cooldown hours when none is configured. */
    public static final int DEFAULT_COOLDOWN_HOURS = 6;

    /** Default jitter percent for student cooldown desynchronization (±25%). */
    public static final int DEFAULT_JITTER_PERCENT = 25;

    /** Maximum jitter percent allowed on student cooldown desynchronization (50%). */
    public static final int MAX_JITTER_PERCENT = 50;

    /** Organización dueña de la configuración. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte a la que aplica la configuración. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Si el cofre está habilitado para la cohorte. */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Cantidad de monedas que otorga por victoria. */
    @Column(name = "reward_coins", nullable = false)
    private int rewardCoins;

    /** Intervalo base de recarga en horas. */
    @Column(name = "cooldown_hours", nullable = false)
    private int cooldownHours;

    /** Porcentaje de dispersión (jitter) entre alumnos (ej. 25 para ±25%). */
    @Column(name = "jitter_percent", nullable = false)
    private int jitterPercent;

    /** Horas que dura el cofre disponible antes de expirar; null si no expira. */
    @Column(name = "expiration_hours")
    private Integer expirationHours;

    /** Minutos adicionales de recarga (0 a 59). */
    @Column(name = "cooldown_minutes", nullable = false)
    private int cooldownMinutes;

    /** Minutos adicionales de disponibilidad (0 a 59). */
    @Column(name = "expiration_minutes", nullable = false)
    private int expirationMinutes;

    /** Si el alumno puede ver la cuenta regresiva. */
    @Builder.Default
    @Column(name = "show_countdown", nullable = false)
    private boolean showCountdown = true;

    /** Última escritura. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
