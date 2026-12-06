package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigRequest;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigResponse;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.ChestConfigEntity;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.ChestConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Servicio de configuración del cofre y cálculo de cooldown desincronizado por estudiante.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class ChestConfigService {

    /** Segundos por hora. */
    private static final long SECONDS_PER_HOUR = 3600L;

    /** Segundos por minuto. */
    private static final long SECONDS_PER_MINUTE = 60L;

    /** Mínimo de segundos de cooldown para evitar spam inmediato. */
    private static final long MIN_COOLDOWN_SECONDS = 60L;

    /** Base porcentual para el cálculo del jitter. */
    private static final long PERCENT_BASE = 100L;

    /** Repositorio de configuración del cofre. */
    private final ChestConfigRepository configRepository;

    /** Repositorio de intentos para calcular tiempos. */
    private final ChestAttemptRepository attemptRepository;

    /** Reloj de la plataforma. */
    private final Clock clock;

    /**
     * Consulta la configuración vigente para la cohorte. Si no existe, devuelve defaults.
     * @param courseCohortId cohorte
     * @return configuración
     */
    @Transactional(readOnly = true)
    public ChestConfigResponse getConfig(UUID courseCohortId) {
        return toResponse(findOrDefaults(courseCohortId));
    }

    /**
     * Guarda la configuración del cofre elegida por el profesor.
     * @param courseCohortId cohorte
     * @param request datos a guardar
     * @return configuración actualizada
     */
    @Transactional
    public ChestConfigResponse saveConfig(UUID courseCohortId, ChestConfigRequest request) {
        Instant now = clock.instant();
        ChestConfigEntity entity = configRepository.findByCourseCohortId(courseCohortId)
                .orElseGet(() -> ChestConfigEntity.builder()
                        .organizationId(OrganizationContext.requireCurrent())
                        .courseCohortId(courseCohortId)
                        .jitterPercent(ChestConfigEntity.DEFAULT_JITTER_PERCENT)
                        .build());

        entity.setEnabled(request.enabled());
        entity.setRewardCoins(request.rewardCoins());
        entity.setCooldownHours(request.cooldownHours());
        // Missing remainder fields preserve requests from hour-only clients.
        entity.setCooldownMinutes(request.cooldownMinutes() == null ? 0 : request.cooldownMinutes());
        entity.setExpirationMinutes(request.expirationMinutes() == null ? 0 : request.expirationMinutes());
        entity.setShowCountdown(request.showCountdown() == null || request.showCountdown());
        int jitter = request.jitterPercent() != null && request.jitterPercent() >= 0
                ? request.jitterPercent() : ChestConfigEntity.DEFAULT_JITTER_PERCENT;
        entity.setJitterPercent(jitter);
        // Zero hours with positive minutes is a limited window, not unlimited availability.
        entity.setExpirationHours(request.expirationHours() != null
                && (request.expirationHours() > 0 || entity.getExpirationMinutes() > 0)
                ? request.expirationHours() : null);
        entity.setUpdatedAt(now);

        return toResponse(configRepository.save(entity));
    }

    /**
     * Monto de monedas que otorga el cofre según la configuración de la cohorte.
     * @param courseCohortId cohorte
     * @return monto en BigDecimal
     */
    @Transactional(readOnly = true)
    public BigDecimal getRewardAmount(UUID courseCohortId) {
        ChestConfigEntity config = findOrDefaults(courseCohortId);
        return BigDecimal.valueOf(config.getRewardCoins());
    }

    /**
     * Verifica si el cofre está habilitado para la cohorte.
     * @param courseCohortId cohorte
     * @return true si está habilitado
     */
    @Transactional(readOnly = true)
    public boolean isEnabled(UUID courseCohortId) {
        return findOrDefaults(courseCohortId).isEnabled();
    }

    /**
     * Calcula la disponibilidad y tiempo de recarga individual para un estudiante con jitter continuo.
     * @param courseCohortId cohorte
     * @param studentId estudiante
     * @return estado de disponibilidad
     */
    @Transactional(readOnly = true)
    public StudentChestStatus checkStatus(UUID courseCohortId, UUID studentId) {
        ChestConfigEntity config = findOrDefaults(courseCohortId);
        if (!config.isEnabled()) {
            return new StudentChestStatus(false, config.getRewardCoins(), false, -1, null, null, config.isShowCountdown());
        }

        Optional<ChestAttemptEntity> lastAttempt = attemptRepository
                .findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(courseCohortId, studentId);
        if (lastAttempt.isEmpty()) {
            // Primer intento del alumno: disponible inmediatamente sin tiempo de expiración
            return new StudentChestStatus(true, config.getRewardCoins(), true, 0, null, null, config.isShowCountdown());
        }

        long attemptCount = attemptRepository.countByCourseCohortIdAndStudentId(courseCohortId, studentId);
        long actualCooldownSeconds = calculateJitteredCooldown(config, studentId, attemptCount);

        ChestAttemptEntity attempt = lastAttempt.get();
        // Abrir un intento sin resolverlo (por abandono o desconexión) consume el cooldown
        // para evitar reinicios de cartas recargando la página.
        Instant lastAt = attempt.getResolvedAt() != null ? attempt.getResolvedAt() : attempt.getCreatedAt();
        Instant nextAvailableAt = lastAt.plusSeconds(actualCooldownSeconds);
        Instant now = clock.instant();

        if (now.isBefore(nextAvailableAt)) {
            long remaining = Duration.between(now, nextAvailableAt).getSeconds();
            return new StudentChestStatus(true, config.getRewardCoins(), false, remaining, nextAvailableAt, null, config.isShowCountdown());
        }

        // El cooldown inicial ya se cumplió: evaluar ciclos periódicos de disponibilidad y expiración
        if (config.getExpirationHours() != null
                && (config.getExpirationHours() > 0 || config.getExpirationMinutes() > 0)) {
            long windowSeconds = config.getExpirationHours() * SECONDS_PER_HOUR + config.getExpirationMinutes() * SECONDS_PER_MINUTE;
            long cycleLength = actualCooldownSeconds + windowSeconds;
            long elapsed = Duration.between(nextAvailableAt, now).getSeconds();
            long cycleOffset = elapsed % cycleLength;

            if (cycleOffset < windowSeconds) {
                // Dentro de la ventana activa del ciclo actual
                Instant expiresAt = now.plusSeconds(windowSeconds - cycleOffset);
                return new StudentChestStatus(true, config.getRewardCoins(), true, 0, null, expiresAt, config.isShowCountdown());
            }

            // Fuera de la ventana: en cooldown hasta que inicie el próximo ciclo de spawn
            long remainingCooldown = cycleLength - cycleOffset;
            Instant nextCycleAvailableAt = now.plusSeconds(remainingCooldown);
            return new StudentChestStatus(true, config.getRewardCoins(), false, remainingCooldown,
                    nextCycleAvailableAt, null, config.isShowCountdown());
        }

        // Sin límite de tiempo: el cofre espera al alumno
        return new StudentChestStatus(true, config.getRewardCoins(), true, 0, null, null, config.isShowCountdown());
    }

    /**
     * Calcula el cooldown en segundos con variación determinista por alumno (±jitter%).
     * @param config configuración del cofre
     * @param studentId identificador del estudiante
     * @param attemptCount cantidad de intentos previos
     * @return tiempo de cooldown efectivo en segundos
     */
    public long calculateJitteredCooldown(ChestConfigEntity config, UUID studentId, long attemptCount) {
        long baseSeconds = config.getCooldownHours() * SECONDS_PER_HOUR + config.getCooldownMinutes() * SECONDS_PER_MINUTE;
        long jitterSpan = (baseSeconds * config.getJitterPercent()) / PERCENT_BASE;
        if (jitterSpan <= 0) {
            return baseSeconds;
        }

        // Hash determinista en base al ID del alumno y el número de intento
        long seed = Objects.hash(studentId.getMostSignificantBits(), studentId.getLeastSignificantBits(), attemptCount);
        long hash = Math.abs(seed);
        long offset = (hash % (2 * jitterSpan + 1)) - jitterSpan;

        return Math.max(MIN_COOLDOWN_SECONDS, baseSeconds + offset);
    }

    /**
     * Configuración guardada o, si el profesor nunca la tocó, la propuesta inicial con
     * el cofre apagado: las monedas que reparte salen de Accounting, así que el cofre
     * solo se juega en las cohortes donde el profesor lo prende.
     * @param courseCohortId cohorte
     * @return la configuración vigente
     */
    private ChestConfigEntity findOrDefaults(UUID courseCohortId) {
        return configRepository.findByCourseCohortId(courseCohortId)
                .orElseGet(() -> ChestConfigEntity.builder()
                        .courseCohortId(courseCohortId)
                        .enabled(false)
                        .rewardCoins(ChestConfigEntity.DEFAULT_REWARD_COINS)
                        .cooldownHours(ChestConfigEntity.DEFAULT_COOLDOWN_HOURS)
                        .jitterPercent(ChestConfigEntity.DEFAULT_JITTER_PERCENT)
                        .expirationHours(null)
                        .build());
    }

    private ChestConfigResponse toResponse(ChestConfigEntity entity) {
        return new ChestConfigResponse(
                entity.isEnabled(),
                entity.getRewardCoins(),
                entity.getCooldownHours(),
                entity.getJitterPercent(),
                entity.getExpirationHours(),
                entity.getCooldownMinutes(),
                entity.getExpirationMinutes(),
                entity.isShowCountdown()
        );
    }
}
