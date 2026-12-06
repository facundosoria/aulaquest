package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigRequest;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.ChestConfigResponse;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.ChestConfigEntity;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.ChestConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestConfigFixtures.enabledConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChestConfigServiceTest {

    private static final UUID ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID COHORT_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID STUDENT_A = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID STUDENT_B = UUID.fromString("00000000-0000-0000-0000-000000000020");

    @Mock
    private ChestConfigRepository configRepository;

    @Mock
    private ChestAttemptRepository attemptRepository;

    private Clock clock;
    private ChestConfigService service;
    private Instant baseTime;

    @BeforeEach
    void setUp() {
        baseTime = Instant.parse("2026-11-01T12:00:00Z");
        clock = Clock.fixed(baseTime, ZoneId.of("UTC"));
        service = new ChestConfigService(configRepository, attemptRepository, clock);
    }

    @Test
    void minuteExpirationAndHiddenCountdownKeepAvailabilityRules() {
        var config = ChestConfigEntity.builder().enabled(true).rewardCoins(2)
                .cooldownHours(0).cooldownMinutes(30).jitterPercent(0)
                .expirationHours(0).expirationMinutes(15).showCountdown(false).build();
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.of(config));
        var attempt = new ChestAttemptEntity();
        attempt.setResolvedAt(baseTime.minusSeconds(35 * 60));
        when(attemptRepository.findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(COHORT_ID, STUDENT_A))
                .thenReturn(Optional.of(attempt));
        when(attemptRepository.countByCourseCohortIdAndStudentId(COHORT_ID, STUDENT_A)).thenReturn(1L);
        var active = service.checkStatus(COHORT_ID, STUDENT_A);
        assertThat(active.available()).isTrue();
        assertThat(active.expiresAt()).isEqualTo(baseTime.plusSeconds(10 * 60));
        assertThat(active.showCountdown()).isFalse();
        attempt.setResolvedAt(baseTime.minusSeconds(46 * 60));
        var waiting = service.checkStatus(COHORT_ID, STUDENT_A);
        assertThat(waiting.available()).isFalse();
        assertThat(waiting.cooldownRemainingSeconds()).isEqualTo(29 * 60);
        assertThat(waiting.showCountdown()).isFalse();
    }

    @Test
    void minuteConfigurationIsPersistedAndUsedForCooldown() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        ChestConfigRequest request = mapper.readValue(
                "{\"enabled\":true,\"reward_coins\":2,\"cooldown_hours\":0,"
                + "\"cooldown_minutes\":30,\"jitter_percent\":0,\"expiration_hours\":0,"
                + "\"expiration_minutes\":15,\"show_countdown\":false}", ChestConfigRequest.class);
        OrganizationContext.withOrganization(ORG_ID, () -> {
            when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.empty());
            when(configRepository.save(any(ChestConfigEntity.class))).thenAnswer(i -> {
                ChestConfigEntity entity = i.getArgument(0);
                assertThat(service.calculateJitteredCooldown(entity, STUDENT_A, 1)).isEqualTo(1800);
                return entity;
            });
            var response = service.saveConfig(COHORT_ID, request);
            assertThat(mapper.valueToTree(response).get("cooldown_minutes").asInt()).isEqualTo(30);
            assertThat(mapper.valueToTree(response).get("show_countdown").asBoolean()).isFalse();
        });
    }

    @Test
    @DisplayName("getConfig sin configuración guardada propone los valores iniciales con el cofre apagado")
    void returnsDefaultsWhenNotConfigured() {
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.empty());

        ChestConfigResponse config = service.getConfig(COHORT_ID);

        assertThat(config.enabled()).isFalse();
        assertThat(config.rewardCoins()).isEqualTo(2);
        assertThat(config.cooldownHours()).isEqualTo(6);
        assertThat(config.jitterPercent()).isEqualTo(25);
        assertThat(config.expirationHours()).isNull();
    }

    @Test
    @DisplayName("saveConfig persiste la configuración del profesor")
    void savesTeacherConfiguration() {
        OrganizationContext.withOrganization(ORG_ID, () -> {
            when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.empty());
            when(configRepository.save(any(ChestConfigEntity.class))).thenAnswer(i -> i.getArgument(0));

            ChestConfigRequest request = new ChestConfigRequest(true, 5, 12, null, 2);
            ChestConfigResponse response = service.saveConfig(COHORT_ID, request);

            assertThat(response.enabled()).isTrue();
            assertThat(response.rewardCoins()).isEqualTo(5);
            assertThat(response.cooldownHours()).isEqualTo(12);
            assertThat(response.jitterPercent()).isEqualTo(25);
            assertThat(response.expirationHours()).isEqualTo(2);

            verify(configRepository).save(any(ChestConfigEntity.class));
        });
    }

    @Test
    @DisplayName("isEnabled es false mientras el profesor no prende el cofre")
    void isDisabledWhenNotConfigured() {
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.empty());

        assertThat(service.isEnabled(COHORT_ID)).isFalse();
    }

    @Test
    @DisplayName("checkStatus sin configuración guardada: el cofre apagado no está disponible")
    void unconfiguredChestIsNotAvailable() {
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.empty());

        StudentChestStatus status = service.checkStatus(COHORT_ID, STUDENT_A);

        assertThat(status.enabled()).isFalse();
        assertThat(status.available()).isFalse();
        assertThat(status.nextAvailableAt()).isNull();
    }

    @Test
    @DisplayName("checkStatus: alumno sin intentos previos puede jugar inmediatamente")
    void newStudentCanPlayImmediately() {
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.of(enabledConfig(COHORT_ID)));
        when(attemptRepository.findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(COHORT_ID, STUDENT_A))
                .thenReturn(Optional.empty());

        StudentChestStatus status = service.checkStatus(COHORT_ID, STUDENT_A);

        assertThat(status.enabled()).isTrue();
        assertThat(status.rewardCoins()).isEqualTo(2);
        assertThat(status.available()).isTrue();
        assertThat(status.cooldownRemainingSeconds()).isZero();
    }

    @Test
    @DisplayName("checkStatus: alumno en cooldown no puede jugar y recibe tiempo restante")
    void studentInCooldownCannotPlay() {
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.of(enabledConfig(COHORT_ID)));

        ChestAttemptEntity lastAttempt = new ChestAttemptEntity();
        lastAttempt.setResolvedAt(baseTime.minusSeconds(3600)); // Jugó hace 1 hora (cooldown base 6h)
        when(attemptRepository.findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(COHORT_ID, STUDENT_A))
                .thenReturn(Optional.of(lastAttempt));
        when(attemptRepository.countByCourseCohortIdAndStudentId(COHORT_ID, STUDENT_A)).thenReturn(1L);

        StudentChestStatus status = service.checkStatus(COHORT_ID, STUDENT_A);

        assertThat(status.available()).isFalse();
        assertThat(status.cooldownRemainingSeconds()).isGreaterThan(0);
        assertThat(status.nextAvailableAt()).isNotNull();
    }

    @Test
    @DisplayName("Desincronización: 200 estudiantes obtienen tiempos de cooldown distribuidos y únicos")
    void desynchronizes200Students() {
        ChestConfigEntity config = ChestConfigEntity.builder()
                .cooldownHours(6)
                .jitterPercent(25)
                .build();

        Set<Long> uniqueCooldowns = new HashSet<>();
        long minSeconds = (long) (6 * 3600 * 0.75); // 16200s (4.5h)
        long maxSeconds = (long) (6 * 3600 * 1.25); // 27000s (7.5h)

        for (int i = 0; i < 200; i++) {
            UUID studentId = UUID.randomUUID();
            long cooldown = service.calculateJitteredCooldown(config, studentId, 1);

            assertThat(cooldown).isBetween(minSeconds, maxSeconds);
            uniqueCooldowns.add(cooldown);
        }

        // Con 200 estudiantes en un rango de 10.800 segundos, la gran mayoría son valores distintos
        assertThat(uniqueCooldowns.size()).isGreaterThan(180);
    }

    @Test
    @DisplayName("checkStatus: tras expirar la ventana en múltiples ciclos, reingresa en cooldown correctamente")
    void cyclicalExpirationHandlesMultipleCycles() {
        ChestConfigEntity config = ChestConfigEntity.builder()
                .enabled(true)
                .rewardCoins(2)
                .cooldownHours(6)
                .jitterPercent(0) // Sin jitter para prueba determinística de tiempos
                .expirationHours(2)
                .build();
        when(configRepository.findByCourseCohortId(COHORT_ID)).thenReturn(Optional.of(config));

        // Último intento hace 20 horas (cooldown 6h + ventana 2h = ciclo de 8h).
        // Ciclo 0: 0h-6h cooldown, 6h-8h disponible.
        // Ciclo 1: 8h-14h cooldown, 14h-16h disponible.
        // Ciclo 2: 16h-22h cooldown -> a las 20h está en cooldown (restan 2h para las 22h).
        ChestAttemptEntity lastAttempt = new ChestAttemptEntity();
        lastAttempt.setResolvedAt(baseTime.minusSeconds(20 * 3600));
        when(attemptRepository.findTopByCourseCohortIdAndStudentIdOrderByCreatedAtDesc(COHORT_ID, STUDENT_A))
                .thenReturn(Optional.of(lastAttempt));
        when(attemptRepository.countByCourseCohortIdAndStudentId(COHORT_ID, STUDENT_A)).thenReturn(1L);

        StudentChestStatus statusAt20h = service.checkStatus(COHORT_ID, STUDENT_A);
        assertThat(statusAt20h.available()).isFalse();
        assertThat(statusAt20h.cooldownRemainingSeconds()).isEqualTo(2 * 3600);
        assertThat(statusAt20h.nextAvailableAt()).isEqualTo(baseTime.plusSeconds(2 * 3600));
        assertThat(statusAt20h.expiresAt()).isNull();

        // Si consultamos a las 22.5 horas del último intento:
        // Ciclo 2 disponible de 22h a 24h -> a las 22.5h está disponible y le restan 1.5h de expiración.
        lastAttempt.setResolvedAt(baseTime.minusSeconds((long) (22.5 * 3600)));
        StudentChestStatus statusAt22Half = service.checkStatus(COHORT_ID, STUDENT_A);
        assertThat(statusAt22Half.available()).isTrue();
        assertThat(statusAt22Half.cooldownRemainingSeconds()).isZero();
        assertThat(statusAt22Half.expiresAt()).isEqualTo(baseTime.plusSeconds((long) (1.5 * 3600)));
    }
}
