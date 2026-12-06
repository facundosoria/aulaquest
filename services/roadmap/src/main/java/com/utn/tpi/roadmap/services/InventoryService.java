package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.inventory.EquipSummary;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryProperties;
import com.utn.tpi.roadmap.clients.inventory.InventoryUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.InventoryDtos.InventoryView;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.UUID;

/**
 * Inventario del alumno para mostrar (HU-35, T-35.1). Proxy a Accounting
 * con la caché corta del cliente; ante una falla muestra el último dato
 * conocido con aviso, sin bloquear la lectura (CA4, acta v1 §6.2).
 * El último dato conocido nunca se usa para decidir el Gate.
 */
@Slf4j
@Service
public class InventoryService {

    /** Clave de {@code messages.properties} del aviso de desactualización. */
    private static final String STALE_NOTICE = "inventory.stale-notice";

    /** Puerto de Accounting. */
    private final InventoryClient inventory;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Textos externalizados (RF-NFR-07). */
    private final MessageSource messages;

    /** Último resumen exitoso por organización, curso y alumno. */
    private final Cache<LastKnownKey, EquipSummary> lastKnown;

    /**
     * Crea el servicio usando el reloj del sistema.
     * @param inventoryClient puerto de Accounting
     * @param resolver matrícula activa con fallback
     * @param messageSource textos externalizados
     * @param properties retención del último dato conocido
     */
    @Autowired
    public InventoryService(InventoryClient inventoryClient, EnrollmentResolver resolver,
                            MessageSource messageSource, InventoryProperties properties) {
        this(inventoryClient, resolver, messageSource, properties, Ticker.systemTicker());
    }

    /**
     * Crea el servicio con reloj inyectable para probar la retención.
     * @param inventoryClient puerto de Accounting
     * @param resolver matrícula activa con fallback
     * @param messageSource textos externalizados
     * @param properties retención del último dato conocido
     * @param ticker reloj de Caffeine
     */
    public InventoryService(InventoryClient inventoryClient, EnrollmentResolver resolver,
                            MessageSource messageSource, InventoryProperties properties, Ticker ticker) {
        this.inventory = inventoryClient;
        this.enrollmentResolver = resolver;
        this.messages = messageSource;
        this.lastKnown = Caffeine.newBuilder()
                .expireAfterWrite(properties.lastKnownRetention())
                .maximumSize(properties.maxCacheSize())
                .ticker(ticker)
                .build();
    }

    /**
     * Vidas, saldo e ítems del alumno; 403 si no está inscripto y 503 si
     * Accounting no responde y no hay último dato conocido.
     * Un 4xx de Accounting no es una caída: se propaga sin degradar.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId alumno autenticado
     * @return el inventario vigente, o el último conocido con aviso
     */
    public InventoryView inventoryFor(UUID courseCohortId, UUID studentId) {
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        LastKnownKey key = new LastKnownKey(OrganizationContext.requireCurrent(), courseCohortId, studentId);
        try {
            EquipSummary summary = inventory.fetchEquipSummary(courseCohortId, studentId);
            lastKnown.put(key, summary);
            return InventoryView.from(summary, null);
        } catch (InventoryUnavailableException exception) {
            EquipSummary last = lastKnown.getIfPresent(key);
            if (last == null) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, exception, "inventory.items-unavailable");
            }
            log.warn("Accounting no respondió el inventario de curso {} y alumno {}: se muestra el dato de {}",
                    courseCohortId, studentId, last.retrievedAt());
            return InventoryView.from(last, messages.getMessage(STALE_NOTICE, null, Locale.getDefault()));
        }
    }

    /**
     * Clave del último dato conocido por organización, curso y alumno.
     * @param organizationId organización propietaria de los datos
     * @param courseCohortId cohorte consultada
     * @param studentId alumno consultado
     */
    private record LastKnownKey(UUID organizationId, UUID courseCohortId, UUID studentId) {
    }
}
